/* FHL Supabase backend: a small Firestore-compatible layer (compat API subset used by the app).
 * Documents live in public.fs_docs (path, data jsonb, rev) and are reached only through whitelisted RPCs.
 * Exposes window.FHLSupabase = { makeFirebase, migrateFromFirebase } and, when the backend flag is
 * "supabase", also installs window.firebase (so the rest of the app runs unchanged). */
(function(){
  'use strict';
  var SB_URL = 'https://vkzylvfwbzerodqirlgb.supabase.co';
  var SB_KEY = 'sb_publishable_2_R9Sf5XjIvONgX1P0PqgQ_jf1LxwCt';
  var POLL_MS = 5000;
  var DELETE_MARK = { '__fs_delete__': true };

  // Signed-in session: every data call is sent through `fhl` with the token the server gave at login.
  var TOKEN_KEY = 'fhl_token';
  var DATA_CALLS = { fs_get:1, fs_get_if_changed:1, fs_list:1, fs_set:1, fs_update:1, fs_delete:1, fs_commit:1, brands_search:1 };
  var memoryToken = '';
  function getToken(){
    try{ return localStorage.getItem(TOKEN_KEY) || sessionStorage.getItem(TOKEN_KEY) || memoryToken; }catch(e){ return memoryToken; }
  }
  function setToken(token, remember){
    memoryToken = token || '';
    try{ localStorage.removeItem(TOKEN_KEY); sessionStorage.removeItem(TOKEN_KEY); }catch(e){}
    if(token){ try{ (remember ? localStorage : sessionStorage).setItem(TOKEN_KEY, token); }catch(e){} }
  }
  function rpc(name, args, timeoutMs){
    var token = getToken();
    var publicDoc = args && typeof args.p === 'string' && args.p.indexOf('appSettings/') === 0;
    if(!token || !DATA_CALLS[name] || publicDoc) return send(name, args, timeoutMs);
    return send('fhl', { t: token, f: name, a: args }, timeoutMs).catch(function(err){
      if(/AUTH_REQUIRED/.test(err.message) && getToken() === token){
        setToken('');
        try{ window.dispatchEvent(new Event('fhl-auth-required')); }catch(e){}
      }
      throw err;
    });
  }

  function send(name, args, timeoutMs){
    var ctl = (typeof AbortController !== 'undefined') ? new AbortController() : null;
    var timer = ctl ? setTimeout(function(){ ctl.abort(); }, timeoutMs || 60000) : null;
    return fetch(SB_URL + '/rest/v1/rpc/' + name, {
      method: 'POST',
      headers: { 'apikey': SB_KEY, 'Authorization': 'Bearer ' + SB_KEY, 'Content-Type': 'application/json' },
      body: JSON.stringify(args),
      signal: ctl ? ctl.signal : undefined
    }).then(function(res){
      return res.text().then(function(text){
        if(timer) clearTimeout(timer);
        var body = null;
        try{ body = text ? JSON.parse(text) : null; }catch(e){ body = null; }
        if(!res.ok){
          var msg = (body && (body.message || body.error)) || ('HTTP ' + res.status);
          var err = new Error(String(msg)); try{ window.FHLSupabase.lastError = name + ': ' + msg; }catch(x){}
          // PGRST202: the database does not have this function (server login not set up yet)
          err.code = /NOT_FOUND/.test(msg) ? 'not-found' : (body && body.code === 'PGRST202') ? 'no-function' : 'unavailable';
          throw err;
        }
        return body;
      });
    }, function(e){
      if(timer) clearTimeout(timer);
      var err = new Error(e && e.name === 'AbortError' ? 'timeout' : (e && e.message) || 'network error');
      err.code = 'unavailable';
      err.offline = true;
      throw err;
    });
  }

  // "a.b.c": v  ->  { a:{ b:{ c:v } } }  (Firestore update() field paths)
  function expandDotted(obj){
    var out = {};
    Object.keys(obj || {}).forEach(function(key){
      var parts = key.split('.'), cur = out;
      for(var i = 0; i < parts.length - 1; i++){
        if(!cur[parts[i]] || typeof cur[parts[i]] !== 'object' || cur[parts[i]].__fs_delete__) cur[parts[i]] = {};
        cur = cur[parts[i]];
      }
      cur[parts[parts.length - 1]] = obj[key];
    });
    return out;
  }
  function clone(v){ return v == null ? v : JSON.parse(JSON.stringify(v)); }
  function autoId(){ var s = ''; var c = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789'; for(var i = 0; i < 20; i++) s += c.charAt(Math.floor(Math.random() * c.length)); return s; }

  function makeFirebase(){
    var listeners = {};   // path -> [listener]
    var apps = [];

    function snapshot(ref, row){
      var exists = !!row;
      return {
        id: ref.id, ref: ref, exists: exists,
        metadata: { hasPendingWrites: false, fromCache: false },
        _rev: exists ? (Number(row.rev) || 0) : 0,
        data: function(){ return exists ? clone(row.data) : undefined; },
        get: function(field){ return exists ? clone(row.data[field]) : undefined; }
      };
    }

    function pokePath(path){
      (listeners[path] || []).slice().forEach(function(l){ l.poll(); });
    }

    function docRef(db, path){
      var parts = path.split('/');
      var ref = {
        id: parts[parts.length - 1], path: path, firestore: db,
        get parent(){ return collRef(db, parts.slice(0, -1).join('/')); },
        collection: function(name){ return collRef(db, path + '/' + name); },
        get: function(){
          return rpc('fs_get', { p: path }).then(function(row){ return snapshot(ref, row); });
        },
        set: function(data, opts){
          return rpc('fs_set', { p: path, d: data || {}, do_merge: !!(opts && opts.merge) }, 120000).then(function(){ pokePath(path); });
        },
        update: function(data){
          return rpc('fs_update', { p: path, d: expandDotted(data) }, 120000).then(function(){ pokePath(path); });
        },
        delete: function(){
          return rpc('fs_delete', { p: path }).then(function(){ pokePath(path); });
        },
        onSnapshot: function(a, b, c){
          var cb = typeof a === 'function' ? a : b;
          var errCb = typeof a === 'function' ? b : c;
          var stopped = false, known = null, busy = false, timer = null;
          var l = { poll: poll };
          (listeners[path] = listeners[path] || []).push(l);
          function emit(row){ if(!stopped) { try{ cb(snapshot(ref, row)); }catch(e){ console.error(e); } } }
          function poll(){
            if(stopped || busy) return;
            busy = true;
            var p = known === null
              ? rpc('fs_get', { p: path }).then(function(row){ known = row ? Number(row.rev) : 0; emit(row); })
              : rpc('fs_get_if_changed', { p: path, known_rev: known }).then(function(res){
                  if(res === null) return;
                  if(res.missing){ known = 0; emit(null); return; }
                  known = Number(res.rev); emit(res);
                });
            p.then(function(){ busy = false; }, function(e){ busy = false; if(errCb && !stopped){ try{ errCb(e); }catch(x){} } });
          }
          function tick(){ if(!stopped && !(typeof document !== 'undefined' && document.hidden)) poll(); }
          function onVis(){ if(typeof document !== 'undefined' && !document.hidden) poll(); }
          timer = setInterval(tick, POLL_MS);
          if(typeof document !== 'undefined') document.addEventListener('visibilitychange', onVis);
          poll();
          return function(){
            stopped = true; clearInterval(timer);
            if(typeof document !== 'undefined') document.removeEventListener('visibilitychange', onVis);
            listeners[path] = (listeners[path] || []).filter(function(x){ return x !== l; });
          };
        }
      };
      return ref;
    }

    function collRef(db, path){
      var parts = path.split('/');
      return {
        id: parts[parts.length - 1], path: path, firestore: db,
        doc: function(id){ return docRef(db, path + '/' + (id || autoId())); },
        get: function(){
          var self = this;
          return rpc('fs_list', { p: path }).then(function(rows){
            var docs = (rows || []).map(function(r){ return snapshot(docRef(db, r.path), r); });
            return { docs: docs, size: docs.length, empty: !docs.length, forEach: function(fn){ docs.forEach(fn); } };
          });
        },
        add: function(data){ var r = docRef(db, path + '/' + autoId()); return r.set(data).then(function(){ return r; }); }
      };
    }

    function makeDb(){
      var db = {
        collection: function(name){ return collRef(db, name); },
        settings: function(){}, enableNetwork: function(){ return Promise.resolve(); },
        disableNetwork: function(){ return Promise.resolve(); }, terminate: function(){ return Promise.resolve(); },
        // Optimistic transaction: reads remember each document's revision, the writes are committed in ONE database
        // transaction (fs_commit) that fails with CONFLICT when any document that was read has changed; then the
        // callback runs again (up to 5 times), like Firestore.
        runTransaction: function(fn){
          var attempt = 0;
          function run(){
            attempt++;
            var reads = {}, writes = [];
            var tx = {
              get: function(ref){ return ref.get().then(function(snap){ reads[ref.path] = snap._rev || 0; return snap; }); },
              set: function(ref, data, opts){ writes.push({ op: 'set', p: ref.path, d: data || {}, merge: !!(opts && opts.merge) }); return tx; },
              update: function(ref, data){ writes.push({ op: 'update', p: ref.path, d: expandDotted(data) }); return tx; },
              delete: function(ref){ writes.push({ op: 'delete', p: ref.path }); return tx; }
            };
            return Promise.resolve(fn(tx)).then(function(result){
              var ops = [], covered = {};
              writes.forEach(function(w){ if(Object.prototype.hasOwnProperty.call(reads, w.p)){ w.rev = reads[w.p]; covered[w.p] = 1; } ops.push(w); });
              Object.keys(reads).forEach(function(path){ if(!covered[path]) ops.push({ op: 'check', p: path, rev: reads[path] }); });
              if(!ops.length) return result;
              return rpc('fs_commit', { ops: ops }, 120000).then(function(){
                ops.forEach(function(o){ if(o.op !== 'check') pokePath(o.p); });
                return result;
              });
            }).catch(function(e){
              if(/CONFLICT/.test(String((e && e.message) || '')) && attempt < 5){
                return new Promise(function(r){ setTimeout(r, 60 * attempt); }).then(run);
              }
              throw e;
            });
          }
          return run();
        }
      };
      return db;
    }

    function firestoreFn(){ return firebase.app().firestore(); }
    firestoreFn.FieldValue = { delete: function(){ return clone(DELETE_MARK); } };

    function makeApp(name){
      var db = makeDb();
      var app = { name: name || '[DEFAULT]', options: {}, firestore: function(){ return db; }, delete: function(){ return Promise.resolve(); } };
      apps.push(app);
      return app;
    }

    var firebase = {
      apps: apps, SDK_VERSION: 'fhl-supabase-1',
      initializeApp: function(cfg, name){
        var n = name || '[DEFAULT]';
        for(var i = 0; i < apps.length; i++){ if(apps[i].name === n) return apps[i]; }
        return makeApp(n);
      },
      app: function(name){
        var n = name || '[DEFAULT]';
        for(var i = 0; i < apps.length; i++){ if(apps[i].name === n) return apps[i]; }
        return makeApp(n);
      },
      firestore: firestoreFn
    };
    return firebase;
  }

  // ---- One-time copy: Firebase (read) -> Supabase (write). Needs the real Firebase SDK to be the active backend.
  async function migrateFromFirebase(fb, progress){
    var out = makeFirebase().app().firestore();
    var src = fb.firestore();
    var copied = 0, skipped = 0;
    function say(m){ try{ progress && progress(m, copied); }catch(e){} }
    async function copyDoc(srcRef, path){
      var snap = await srcRef.get();
      if(!snap.exists){ skipped++; return null; }
      await out.collection(path.split('/')[0]).doc(path.split('/').slice(1).join('/')).set(snap.data());
      copied++;
      return snap.data();
    }
    // copies every doc of a sub-collection (with its own chunk sub-collections when asked)
    async function copySub(srcColl, path, chunkName, filter){
      var qs = await srcColl.get();
      var docs = qs.docs.filter(function(d){ return !filter || filter(d); });
      for(var i = 0; i < docs.length; i++){
        var d = docs[i], p = path + '/' + d.id;
        await out.collection(p.split('/')[0]).doc(p.split('/').slice(1).join('/')).set(d.data());
        copied++;
        if(chunkName){
          var cq = await d.ref.collection(chunkName).get();
          for(var j = 0; j < cq.docs.length; j++){
            var cp = p + '/' + chunkName + '/' + cq.docs[j].id;
            await out.collection(cp.split('/')[0]).doc(cp.split('/').slice(1).join('/')).set(cq.docs[j].data());
            copied++;
          }
        }
        say(path + ' ' + (i + 1) + '/' + docs.length);
      }
    }
    var root = src.collection('stockScannerApp');
    var names = ['sharedData', 'excelData', 'pdfData', 'reportData', 'brandsData', 'stockMovementData', 'loginRequests'];
    var rootData = {};
    for(var n = 0; n < names.length; n++){
      say(names[n]);
      rootData[names[n]] = await copyDoc(root.doc(names[n]), 'stockScannerApp/' + names[n]);
    }
    await copySub(root.doc('pdfData').collection('payloads'), 'stockScannerApp/pdfData/payloads', 'chunks');
    await copySub(root.doc('reportData').collection('rows'), 'stockScannerApp/reportData/rows', 'chunks');
    var bAct = rootData.brandsData && String(rootData.brandsData.activeVersion || '');
    if(bAct) await copySub(root.doc('brandsData').collection('versions'), 'stockScannerApp/brandsData/versions', 'chunks', function(d){ return d.id === bAct; });
    var mAct = rootData.stockMovementData && String(rootData.stockMovementData.activeVersion || '');
    if(mAct) await copySub(root.doc('stockMovementData').collection('versions'), 'stockScannerApp/stockMovementData/versions', 'chunks', function(d){ return d.id === mAct; });
    return { copied: copied, skipped: skipped };
  }

  // Loads the real Firebase SDK on demand (for the one-time copy) without replacing the Supabase-backed window.firebase.
  function loadScript(src){ return new Promise(function(res, rej){ var sc = document.createElement('script'); sc.src = src; sc.onload = res; sc.onerror = function(){ rej(new Error('could not load ' + src)); }; document.head.appendChild(sc); }); }
  async function loadFirebaseSdk(){
    if(window.__fhlRealFirebase) return window.__fhlRealFirebase;
    var shim = window.firebase;
    await loadScript('https://www.gstatic.com/firebasejs/10.14.1/firebase-app-compat.js');
    await loadScript('https://www.gstatic.com/firebasejs/10.14.1/firebase-firestore-compat.js');
    window.__fhlRealFirebase = window.firebase;
    if(shim) window.firebase = shim;
    return window.__fhlRealFirebase;
  }
  window.FHLSupabase = { makeFirebase: makeFirebase, migrateFromFirebase: migrateFromFirebase, loadFirebaseSdk: loadFirebaseSdk, rpc: rpc, url: SB_URL, getToken: getToken, setToken: setToken };
  var useSb;
  useSb = true; try{ useSb = localStorage.getItem('fhl_backend') !== 'firebase'; }catch(e){}
  if(useSb || window.__FHL_FORCE_SUPABASE__) window.firebase = makeFirebase();
  window.FHLSupabase.active = true;
})();
