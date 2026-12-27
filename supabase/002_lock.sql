-- Run ONLY after every phone has the app version with server login.
-- Old app versions stop syncing. They still see the update notice.
-- Emergency rollback: select fhl_auth.unlock();
select fhl_auth.lock();
