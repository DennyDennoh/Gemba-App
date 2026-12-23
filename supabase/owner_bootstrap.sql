-- =============================================================================
-- Gemba — One-Time Owner Activation Code Bootstrap
-- File: supabase/owner_bootstrap.sql
--
-- Run ONCE manually in the Supabase SQL Editor after running schema.sql and
-- phase2_rpc.sql. It generates a single-use 6-digit activation code (valid for
-- 30 minutes) for the seeded Owner account (Kgn71590 — Dennis Githinji), stores
-- ONLY its bcrypt hash in auth_codes, and prints the code once in the result.
-- =============================================================================

do $$
declare
  v_owner_id uuid;
  v_code text;
  v_expires timestamptz := now() + interval '30 minutes';
begin
  select id into v_owner_id
    from public.staff
   where staff_number = 'Kgn71590';

  if v_owner_id is null then
    raise exception 'Owner account Kgn71590 not found. Run supabase/schema.sql first.';
  end if;

  update public.auth_codes
     set used_at = now()
   where staff_id = v_owner_id
     and purpose = 'activation'
     and used_at is null;

  v_code := lpad(
    (abs(('x' || encode(gen_random_bytes(8), 'hex'))::bit(63)::bigint) % 1000000)::text,
    6,
    '0'
  );

  insert into public.auth_codes (staff_id, purpose, code_hash, issued_by, expires_at)
  values (
    v_owner_id,
    'activation',
    crypt(v_code, gen_salt('bf', 10)),
    v_owner_id,
    v_expires
  );

  raise notice 'Owner activation code for Kgn71590: % (expires at %)', v_code, v_expires;
end;
$$;
