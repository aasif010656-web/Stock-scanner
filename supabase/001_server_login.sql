-- FHL server login. Adding this changes nothing for existing app versions:
-- data is locked only after `select fhl_auth.lock();` (see 002_lock.sql).
begin;

create extension if not exists pgcrypto with schema extensions;

create schema if not exists fhl_auth;
revoke all on schema fhl_auth from public, anon, authenticated;

create table if not exists fhl_auth.settings(id int primary key default 1 check (id = 1), locked boolean not null default false);
insert into fhl_auth.settings(id) values (1) on conflict do nothing;
create table if not exists fhl_auth.secrets(username text primary key, pw text not null, updated_at timestamptz not null default now());
create table if not exists fhl_auth.backup(id bigserial primary key, taken_at timestamptz not null default now(), path text not null, field text not null, value jsonb);
create table if not exists fhl_auth.sessions(
  token_hash text primary key, username text not null, client_sid text, device_id text, device_name text,
  logout_seq bigint not null default 0, admin_checkin boolean not null default false,
  created_at timestamptz not null default now(), last_seen timestamptz not null default now(), expires_at timestamptz not null);
create table if not exists fhl_auth.attempts(id bigserial primary key, username text not null, device text not null, ip text not null, known boolean not null, at timestamptz not null default now());
create index if not exists attempts_user_at on fhl_auth.attempts(username, at);
create index if not exists attempts_ip_at on fhl_auth.attempts(ip, at);
create table if not exists fhl_auth.devices(username text not null, device text not null, primary key(username, device));

alter table fhl_auth.settings enable row level security;
alter table fhl_auth.secrets enable row level security;
alter table fhl_auth.backup enable row level security;
alter table fhl_auth.sessions enable row level security;
alter table fhl_auth.attempts enable row level security;
alter table fhl_auth.devices enable row level security;

create or replace function fhl_auth.is_locked() returns boolean language sql stable as
$$ select coalesce((select locked from fhl_auth.settings where id = 1), false) $$;
create or replace function fhl_auth.doc(p text) returns jsonb language sql stable as
$$ select coalesce((select data from public.fs_docs where path = p), '{}'::jsonb) $$;
create or replace function fhl_auth.sha(t text) returns text language sql immutable as
$$ select encode(extensions.digest(convert_to(t, 'UTF8'), 'sha256'), 'hex') $$;
-- Stored in documents instead of a password hash once locked. It never matches any password.
create or replace function fhl_auth.placeholder() returns text language sql immutable as
$$ select 'h1$0000000000000000$' || repeat('0', 64) $$;
create or replace function fhl_auth.obj(j jsonb) returns jsonb language sql immutable as
$$ select case when jsonb_typeof(j) = 'object' then j else '{}'::jsonb end $$;
create or replace function fhl_auth.arr(j jsonb) returns jsonb language sql immutable as
$$ select case when jsonb_typeof(j) = 'array' then j else '[]'::jsonb end $$;

create or replace function fhl_auth.pw_ok(stored text, entered text) returns boolean language plpgsql stable as $$
begin
  if coalesce(stored, '') = '' or coalesce(entered, '') = '' or stored = fhl_auth.placeholder() then return false; end if;
  if stored like '$2%' then return extensions.crypt(entered, stored) = stored; end if;
  if stored ~ '^h1\$[0-9a-f]{16}\$[0-9a-f]{64}$' then
    return fhl_auth.sha(split_part(stored, '$', 2) || '|' || entered) = split_part(stored, '$', 3);
  end if;
  return stored = entered;
end $$;

-- A user exactly as the app sees it: control/access wins over the old sharedData lists.
-- Returns null for unknown or deleted users.
create or replace function fhl_auth.user_rec(uname text) returns jsonb language plpgsql stable as $$
declare acc jsonb; shared jsonb; rec jsonb; key text; pw text; role jsonb; locked boolean := fhl_auth.is_locked();
begin
  acc := fhl_auth.obj(fhl_auth.doc('stockScannerApp/sharedData/control/access')->'users');
  if locked then
    select username into key from fhl_auth.secrets where lower(username) = lower(uname) order by (username = uname) desc limit 1;
  else
    shared := fhl_auth.doc('stockScannerApp/sharedData');
    select k into key from (
      select jsonb_object_keys(fhl_auth.obj(shared->'appUsers')) k union select jsonb_object_keys(acc)) x
      where lower(k) = lower(uname) order by (k = uname) desc limit 1;
  end if;
  if key is null then return null; end if;
  rec := fhl_auth.obj(acc->key);
  if key <> 'Asif' and coalesce(rec->>'deleted', 'false') = 'true' then return null; end if;
  if locked then
    select s.pw into pw from fhl_auth.secrets s where s.username = key;
  else
    pw := coalesce(nullif(rec->>'pw', ''), shared->'appUsers'->>key);
  end if;
  if key = 'Asif' or coalesce(rec->>'role', '') <> '' then role := rec;
  else role := fhl_auth.obj(coalesce(shared, fhl_auth.doc('stockScannerApp/sharedData'))->'userRoles'->key); end if;
  return jsonb_build_object('name', key, 'pw', coalesce(pw, ''),
    'role', case when key = 'Asif' then 'admin' else coalesce(nullif(lower(trim(role->>'role')), ''), 'staff') end,
    'partyCodes', fhl_auth.arr(role->'partyCodes'), 'brandCodes', fhl_auth.arr(role->'brandCodes'));
end $$;

-- The session behind a token, or null. Removed users, revoked devices and "log out all promoters" end it.
create or replace function fhl_auth.session(t text) returns jsonb language plpgsql as $$
declare s fhl_auth.sessions; u jsonb; acc jsonb;
begin
  if coalesce(t, '') = '' then return null; end if;
  select * into s from fhl_auth.sessions where token_hash = fhl_auth.sha(t) and expires_at > now();
  if not found then return null; end if;
  u := fhl_auth.user_rec(s.username);
  if u is null then return null; end if;
  acc := fhl_auth.doc('stockScannerApp/sharedData/control/access');
  if coalesce(acc->'sessions'->s.client_sid->>'revokedAt', '') ~ '^[1-9]' then return null; end if;
  if u->>'role' = 'promoter' and not s.admin_checkin
     and coalesce((acc->'promoter'->>'logoutSeq')::numeric, 0) > s.logout_seq then return null; end if;
  if s.last_seen < now() - interval '5 minutes' then
    update fhl_auth.sessions set last_seen = now(), expires_at = now() + interval '30 days' where token_hash = s.token_hash;
  end if;
  return u - 'pw' || jsonb_build_object('sid', s.client_sid, 'hash', s.token_hash, 'adminCheckIn', s.admin_checkin);
end $$;

create or replace function public.app_session(t text) returns jsonb
language plpgsql security definer set search_path to 'public' as $$
declare s jsonb := fhl_auth.session(t);
begin
  if s is null then return jsonb_build_object('ok', false); end if;
  return jsonb_build_object('ok', true, 'username', s->>'name', 'role', s->>'role',
    'partyCodes', s->'partyCodes', 'brandCodes', s->'brandCodes');
end $$;

create or replace function public.app_login(username text, password text, device_id text default '',
  device_name text default '', client_sid text default '', request_id text default null)
returns jsonb language plpgsql security definer set search_path to 'public' as $$
declare
  uname text := lower(left(trim(coalesce(username, '')), 80));
  entered text := left(trim(coalesce(password, '')), 200);
  dev text := fhl_auth.sha(coalesce(device_id, ''));
  headers json; addr text; is_known boolean; wait_until timestamptz;
  u jsonb; admin jsonb; checkin boolean := false; ok boolean := false;
  shared jsonb; acc jsonb; req jsonb; rid text; token text;
begin
  if uname = '' or entered = '' then return jsonb_build_object('ok', false, 'error', 'invalid'); end if;
  begin headers := nullif(current_setting('request.headers', true), '')::json; exception when others then headers := null; end;
  addr := coalesce(nullif(headers->>'cf-connecting-ip', ''), trim(split_part(coalesce(headers->>'x-forwarded-for', ''), ',', 1)));
  addr := case when addr = '' then '' else fhl_auth.sha(addr) end;

  -- One attempt per user at a time, so parallel guesses cannot slip past the limit.
  perform pg_advisory_xact_lock(hashtext('fhl-login:' || uname));
  delete from fhl_auth.attempts where at < now() - interval '1 day';
  is_known := exists (select 1 from fhl_auth.devices d where d.username = uname and d.device = dev);

  select max(w) into wait_until from (
    -- 5 wrong tries on one device: 5 minutes
    select max(a.at) + interval '5 minutes' w from fhl_auth.attempts a
      where a.username = uname and a.device = dev and a.at > now() - interval '5 minutes' having count(*) >= 5
    union all -- devices that never logged in as this user share 20 an hour and 60 a day
    select min(a.at) + interval '1 hour' from fhl_auth.attempts a
      where not is_known and a.username = uname and not a.known and a.at > now() - interval '1 hour' having count(*) >= 20
    union all
    select min(a.at) + interval '1 day' from fhl_auth.attempts a
      where not is_known and a.username = uname and not a.known and a.at > now() - interval '1 day' having count(*) >= 60
    union all
    select min(a.at) + interval '1 day' from fhl_auth.attempts a
      where is_known and a.username = uname and a.device = dev and a.at > now() - interval '1 day' having count(*) >= 50
    union all -- one network address
    select min(a.at) + interval '10 minutes' from fhl_auth.attempts a
      where addr <> '' and a.ip = addr and a.at > now() - interval '10 minutes' having count(*) >= 30
  ) x;
  if wait_until is not null and wait_until > now() then
    return jsonb_build_object('ok', false, 'error', 'locked', 'wait', ceil(extract(epoch from wait_until - now())));
  end if;

  u := fhl_auth.user_rec(uname);
  if u is not null then
    ok := fhl_auth.pw_ok(u->>'pw', entered);
    if ok and fhl_auth.is_locked() and u->>'pw' not like '$2%' then
      update fhl_auth.secrets s set pw = extensions.crypt(entered, extensions.gen_salt('bf', 10)), updated_at = now() where s.username = u->>'name';
    end if;
    -- Admin check-in: a user's ID + Asif's own password opens that user's ID.
    if not ok and u->>'name' <> 'Asif' then
      admin := fhl_auth.user_rec('Asif');
      if admin is not null and fhl_auth.pw_ok(admin->>'pw', entered) then ok := true; checkin := true; end if;
    end if;
  end if;
  if not ok then
    insert into fhl_auth.attempts(username, device, ip, known) values (uname, dev, addr, is_known);
    return jsonb_build_object('ok', false, 'error', 'invalid');
  end if;

  acc := fhl_auth.doc('stockScannerApp/sharedData/control/access');
  if not checkin and u->>'role' = 'promoter' and coalesce(acc->'promoter'->>'locked', 'false') = 'true' then
    return jsonb_build_object('ok', false, 'error', 'app_locked');
  end if;

  -- Login approval: only the admin can change the request's status once data is locked.
  if u->>'name' <> 'Asif' and not checkin then
    shared := fhl_auth.doc('stockScannerApp/sharedData');
    if coalesce(shared->>'loginApprovalEnabled', 'true') <> 'false' then
      req := case when request_id is null then null else shared->'loginRequests'->request_id end;
      if req is not null and (req->>'username' <> u->>'name' or req->>'deviceId' <> coalesce(app_login.device_id, '')) then req := null; end if;
      if req is not null and (extract(epoch from now()) * 1000 - (req->>'ts')::numeric) > 180000 then
        return jsonb_build_object('ok', false, 'status', 'expired');
      end if;
      if req is null then
        if request_id is not null then return jsonb_build_object('ok', false, 'status', 'expired'); end if;
        rid := 'r' || encode(extensions.gen_random_bytes(8), 'hex');
        insert into public.fs_docs as f (path, data) values ('stockScannerApp/sharedData', '{}'::jsonb) on conflict (path) do nothing;
        update public.fs_docs f set rev = f.rev + 1, updated_at = now(),
          data = public.fs_merge(f.data, jsonb_build_object('loginRequests', jsonb_build_object(rid, jsonb_build_object(
            'username', u->>'name', 'deviceId', left(coalesce(app_login.device_id, ''), 100), 'deviceName', left(coalesce(app_login.device_name, ''), 100),
            'ts', floor(extract(epoch from now()) * 1000), 'status', 'pending'))))
          where f.path = 'stockScannerApp/sharedData';
        return jsonb_build_object('ok', false, 'status', 'pending', 'requestId', rid, 'topic', coalesce(shared->>'loginApprovalNtfyTopic', ''));
      end if;
      if req->>'status' = 'pending' then return jsonb_build_object('ok', false, 'status', 'pending', 'requestId', request_id); end if;
      update public.fs_docs f set rev = f.rev + 1, updated_at = now(), data = f.data #- array['loginRequests', request_id]
        where f.path = 'stockScannerApp/sharedData';
      if req->>'status' <> 'approved' then return jsonb_build_object('ok', false, 'status', 'denied'); end if;
    end if;
  end if;

  token := encode(extensions.gen_random_bytes(32), 'hex');
  delete from fhl_auth.sessions s where s.expires_at < now();
  insert into fhl_auth.sessions(token_hash, username, client_sid, device_id, device_name, logout_seq, admin_checkin, expires_at)
    values (fhl_auth.sha(token), u->>'name', left(coalesce(app_login.client_sid, ''), 100), left(coalesce(app_login.device_id, ''), 100),
      left(coalesce(app_login.device_name, ''), 100), coalesce((acc->'promoter'->>'logoutSeq')::numeric, 0), checkin, now() + interval '30 days');
  if coalesce(app_login.device_id, '') <> '' and not checkin then
    insert into fhl_auth.devices(username, device) values (uname, dev) on conflict do nothing;
  end if;
  delete from fhl_auth.attempts a where a.username = uname and a.device = dev;
  return jsonb_build_object('ok', true, 'token', token, 'username', u->>'name', 'role', u->>'role',
    'partyCodes', u->'partyCodes', 'brandCodes', u->'brandCodes', 'adminCheckIn', checkin);
end $$;

create or replace function public.app_logout(t text) returns boolean
language plpgsql security definer set search_path to 'public' as $$
declare s fhl_auth.sessions;
begin
  delete from fhl_auth.sessions x where x.token_hash = fhl_auth.sha(coalesce(t, '')) returning * into s;
  if not found then return false; end if;
  update public.fs_docs f set rev = f.rev + 1, updated_at = now(),
    data = jsonb_set(f.data, array['sessions', s.client_sid, 'loggedOutAt'], to_jsonb(floor(extract(epoch from now()) * 1000)))
    where f.path = 'stockScannerApp/sharedData/control/access' and f.data->'sessions' ? s.client_sid;
  return true;
end $$;

-- What a signed-in user may write. Keys that control accounts are admin-only.
create or replace function fhl_auth.filter_write(s jsonb, p text, d jsonb) returns jsonb language plpgsql stable as $$
declare admin boolean := s->>'name' = 'Asif' and not coalesce((s->>'adminCheckIn')::boolean, false);
  res jsonb := d; keys text; k text; v jsonb; old jsonb; mine jsonb := '{}';
begin
  if jsonb_typeof(d) is distinct from 'object' then raise exception 'document must be an object'; end if;
  if not admin then
    if p = 'stockScannerApp/loginRequests' then raise exception 'FORBIDDEN: admin only'; end if;
    if p = 'stockScannerApp/sharedData' then
      res := d - array['appUsers','userRoles','appLocked','loginApprovalEnabled','loginApprovalNtfyTopic','loginRequests','contactAdminLink','activeSessions'];
    elsif p = 'stockScannerApp/sharedData/control/access' then
      old := fhl_auth.obj(fhl_auth.doc(p)->'sessions');
      for k, v in select * from jsonb_each(fhl_auth.obj(d->'sessions')) loop
        if v->>'username' = s->>'name' and coalesce(old->k->>'username', s->>'name') = s->>'name' then
          mine := mine || jsonb_build_object(k, v - 'revokedAt');
        end if;
      end loop;
      res := case when mine = '{}'::jsonb then '{}'::jsonb else jsonb_build_object('sessions', mine) end;
    elsif p like 'stockScannerApp/sharedData/%' then
      raise exception 'FORBIDDEN: admin only';
    end if;
  end if;
  if fhl_auth.is_locked() and jsonb_typeof(res->'appUsers') = 'object' then
    -- passwords never go back into a readable document
    for k, v in select * from jsonb_each(res->'appUsers') loop
      if jsonb_typeof(v) = 'string' then res := jsonb_set(res, array['appUsers', k], to_jsonb(fhl_auth.placeholder())); end if;
    end loop;
  end if;
  return res;
end $$;

-- Admin changes to users (control/access) keep the private password table in step.
create or replace function fhl_auth.apply_user_changes(s jsonb, p text, d jsonb) returns jsonb language plpgsql as $$
declare res jsonb := d; k text; v jsonb; newpw text; oldpw text;
begin
  if p <> 'stockScannerApp/sharedData/control/access' or not fhl_auth.is_locked() then return res; end if;
  for k, v in select * from jsonb_each(fhl_auth.obj(d->'users')) loop
    if jsonb_typeof(v) <> 'object' then continue; end if;
    if k <> 'Asif' and (v->>'deleted' = 'true' or v ? '__fs_delete__') then
      delete from fhl_auth.secrets x where x.username = k;
      delete from fhl_auth.sessions x where x.username = k;
      delete from fhl_auth.devices x where x.username = lower(k);
    else
      newpw := v->>'pw';
      if coalesce(newpw, '') <> '' and newpw <> fhl_auth.placeholder() then
        select pw into oldpw from fhl_auth.secrets x where x.username = k;
        if oldpw is distinct from newpw then
          insert into fhl_auth.secrets(username, pw) values (k, newpw)
            on conflict (username) do update set pw = excluded.pw, updated_at = now();
          delete from fhl_auth.sessions x where x.username = k and x.token_hash <> s->>'hash';
          delete from fhl_auth.attempts x where x.username = lower(k);
        end if;
      end if;
      if v ? 'pw' then res := jsonb_set(res, array['users', k, 'pw'], to_jsonb(fhl_auth.placeholder())); end if;
    end if;
  end loop;
  return res;
end $$;

create or replace function fhl_auth.check_delete(s jsonb, p text) returns void language plpgsql as $$
begin
  if (s->>'name' <> 'Asif' or coalesce((s->>'adminCheckIn')::boolean, false))
     and (p ~ '^stockScannerApp/sharedData(/.*)?$' or p ~ '^stockScannerApp/[^/]+$') then
    raise exception 'FORBIDDEN: admin only';
  end if;
end $$;

create or replace function fhl_auth.filter_read(s jsonb, p text, r jsonb) returns jsonb language sql stable as $$
  select case when r is not null and p = 'stockScannerApp/sharedData' and s->>'role' <> 'admin' and r ? 'data'
    then jsonb_set(r, '{data}', (r->'data') - 'loginApprovalNtfyTopic') else r end
$$;

-- Every data call of a signed-in app goes through here.
create or replace function public.fhl(t text, f text, a jsonb default '{}'::jsonb) returns jsonb
language plpgsql security definer set search_path to 'public' as $$
declare s jsonb := fhl_auth.session(t); p text := a->>'p'; d jsonb; o jsonb; ops jsonb := '[]';
begin
  if s is null then raise exception 'AUTH_REQUIRED: please log in again'; end if;
  perform set_config('fhl.user', s->>'name', true);
  case f
    when 'fs_get' then return fhl_auth.filter_read(s, p, public.fs_get(p));
    when 'fs_get_if_changed' then return fhl_auth.filter_read(s, p, public.fs_get_if_changed(p, (a->>'known_rev')::bigint));
    when 'fs_list' then return public.fs_list(p);
    when 'fs_set' then
      if not public.fs_path_allowed(p, true) then raise exception 'path not allowed'; end if;
      d := fhl_auth.apply_user_changes(s, p, fhl_auth.filter_write(s, p, a->'d'));
      return public.fs_set(p, d, coalesce((a->>'do_merge')::boolean, false)
        or (s->>'name' <> 'Asif' and p like 'stockScannerApp/sharedData%'));
    when 'fs_update' then
      if not public.fs_path_allowed(p, true) then raise exception 'path not allowed'; end if;
      d := fhl_auth.apply_user_changes(s, p, fhl_auth.filter_write(s, p, a->'d'));
      return public.fs_update(p, d);
    when 'fs_delete' then
      perform fhl_auth.check_delete(s, p);
      return to_jsonb(public.fs_delete(p));
    when 'fs_commit' then
      for o in select * from jsonb_array_elements(a->'ops') loop
        p := o->>'p';
        if not public.fs_path_allowed(p, (o->>'op') <> 'check') then raise exception 'path not allowed'; end if;
        if o->>'op' = 'delete' then perform fhl_auth.check_delete(s, p);
        elsif o->>'op' in ('set', 'update') then
          d := fhl_auth.apply_user_changes(s, p, fhl_auth.filter_write(s, p, o->'d'));
          o := jsonb_set(o, '{d}', d);
          if o->>'op' = 'set' and s->>'name' <> 'Asif' and p like 'stockScannerApp/sharedData%' then o := o || '{"merge":true}'; end if;
        end if;
        ops := ops || jsonb_build_array(o);
      end loop;
      return public.fs_commit(ops);
    when 'brands_search' then return public.brands_search(a->>'q', coalesce((a->>'lim')::int, 30));
    else raise exception 'unknown call';
  end case;
end $$;

-- Unchanged until locked; then data needs a signed-in session. App update info stays public.
create or replace function public.fs_path_allowed(p text, writing boolean) returns boolean
language plpgsql stable security definer set search_path to 'public' as $$
begin
  if p ~ '^appSettings/[^/]+$' then return not writing; end if;
  if p ~ '^stockScannerApp/(sharedData|excelData|pdfData|reportData|brandsData|stockMovementData)(/.*)?$'
     or p = 'stockScannerApp/loginRequests'
     or p ~ '^stockScannerApp/clientErrors/events/[^/]+$' then
    return not fhl_auth.is_locked() or coalesce(current_setting('fhl.user', true), '') <> '';
  end if;
  return false;
end $$;

-- brands_search reads the tables directly, so it needs the same check.
do $do$
declare src text := pg_get_functiondef('public.brands_search(text,integer)'::regprocedure);
  marker text := 'if length(needle) < 2 then';
begin
  if position('brandsData'', false) then raise' in src) > 0 then return; end if;
  if position(marker in src) = 0 then raise exception 'brands_search changed; update this migration'; end if;
  execute replace(src, marker,
    'if not public.fs_path_allowed(''stockScannerApp/brandsData'', false) then raise exception ''path not allowed''; end if;' || E'\n  ' || marker);
end $do$;

create or replace function fhl_auth.lock() returns text language plpgsql set search_path to 'public' as $$
declare names text[]; n text; u jsonb; acc jsonb; rec jsonb; newacc jsonb; r record; ph text := fhl_auth.placeholder(); count int := 0;
begin
  if fhl_auth.is_locked() then return 'already locked'; end if;
  acc := fhl_auth.doc('stockScannerApp/sharedData/control/access');
  select array_agg(distinct k) into names from (
    select jsonb_object_keys(fhl_auth.obj(fhl_auth.doc('stockScannerApp/sharedData')->'appUsers')) k
    union select jsonb_object_keys(fhl_auth.obj(acc->'users'))) x;
  if fhl_auth.user_rec('Asif') is null or (fhl_auth.user_rec('Asif')->>'pw') in ('', ph) then
    raise exception 'no admin password found; not locking';
  end if;
  insert into fhl_auth.backup(path, field, value)
    select path, 'appUsers', data->'appUsers' from public.fs_docs where data ? 'appUsers';
  insert into fhl_auth.backup(path, field, value)
    select path, 'users', data->'users' from public.fs_docs where path = 'stockScannerApp/sharedData/control/access';
  delete from fhl_auth.secrets where true;
  newacc := fhl_auth.obj(acc->'users');
  foreach n in array names loop
    u := fhl_auth.user_rec(n);
    if u is null or u->>'name' <> n or u->>'pw' in ('', ph) then continue; end if;
    insert into fhl_auth.secrets(username, pw) values (n, u->>'pw');
    rec := fhl_auth.obj(newacc->n) || jsonb_build_object('pw', ph, 'deleted', false);
    if n <> 'Asif' then rec := rec || jsonb_build_object('role', u->>'role', 'partyCodes', u->'partyCodes', 'brandCodes', u->'brandCodes'); end if;
    newacc := newacc || jsonb_build_object(n, rec);
    count := count + 1;
  end loop;
  -- remove every readable copy of a password
  for r in select k from jsonb_object_keys(newacc) k loop
    if newacc->r.k ? 'pw' then newacc := jsonb_set(newacc, array[r.k, 'pw'], to_jsonb(ph)); end if;
  end loop;
  insert into public.fs_docs(path, data) values ('stockScannerApp/sharedData/control/access', jsonb_build_object('users', newacc))
    on conflict (path) do update set data = public.fs_docs.data || jsonb_build_object('users', newacc), rev = public.fs_docs.rev + 1, updated_at = now();
  update public.fs_docs f set rev = f.rev + 1, updated_at = now(), data = jsonb_set(f.data, '{appUsers}',
      coalesce((select jsonb_object_agg(k, ph) from jsonb_object_keys(fhl_auth.obj(f.data->'appUsers')) k
        where exists (select 1 from fhl_auth.secrets s where s.username = k)), '{}'::jsonb))
    where f.data ? 'appUsers';
  update fhl_auth.settings set locked = true where id = 1;
  return 'locked: ' || count || ' users';
end $$;

-- Emergency rollback: puts the old password lists back and reopens the data.
create or replace function fhl_auth.unlock() returns text language plpgsql set search_path to 'public' as $$
declare r record;
begin
  if not fhl_auth.is_locked() then return 'not locked'; end if;
  for r in select distinct on (path, field) path, field, value from fhl_auth.backup where value is not null order by path, field, id desc loop
    update public.fs_docs f set rev = f.rev + 1, updated_at = now(), data = jsonb_set(f.data, array[r.field], r.value) where f.path = r.path;
  end loop;
  update fhl_auth.settings set locked = false where id = 1;
  return 'unlocked';
end $$;

revoke execute on all functions in schema fhl_auth from public, anon, authenticated;
grant execute on function public.app_session(text), public.app_logout(text), public.fhl(text, text, jsonb),
  public.app_login(text, text, text, text, text, text) to anon, authenticated;

commit;
