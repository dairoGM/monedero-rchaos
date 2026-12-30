-- ============================================================================
-- 1.8.7: la cuenta master no se puede desactivar, tampoco desde una version anterior de la
-- app ni por otro gerente. Se aplica despues de 011. No cambia ningun dato.
-- ============================================================================
begin;

-- Igual que en 001 y 010, mas esa comprobacion.
create or replace function public.app_save_user(p_token uuid, p_id uuid, p_name text, p_username text,
    p_role text, p_active boolean, p_password text) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare me public.app_users; u public.app_users; v_username text; v_pass boolean := coalesce(p_password, '') <> '';
begin
    perform app_lock();
    me := app_require_master(p_token);
    if length(trim(coalesce(p_name, ''))) = 0 then raise exception 'Escribe el nombre'; end if;
    if p_role is null or p_role not in ('master', 'operator') then raise exception 'Rol inválido'; end if;
    v_username := app_check_username(p_username);
    if exists (select 1 from app_users where username = v_username and id is distinct from p_id) then
        raise exception 'Ese usuario ya existe';
    end if;
    if p_id is null or v_pass then perform app_check_password(p_password); end if;
    if p_id is null then
        insert into app_users (name, username, password_hash, role, must_change)
        values (trim(p_name), v_username, crypt(p_password, gen_salt('bf', 10)), p_role, true) returning * into u;
        return app_user_json(u);
    end if;
    if p_id = me.id and (p_role <> 'master' or not coalesce(p_active, true)) then
        raise exception 'No puedes quitarte el rol de gerente ni desactivar tu propia cuenta';
    end if;
    if not coalesce(p_active, true) and exists (select 1 from app_users where id = p_id and username = 'master' and active) then
        raise exception 'El usuario master no se puede desactivar';
    end if;
    update app_users set name = trim(p_name), username = v_username, role = p_role, active = coalesce(p_active, active),
           password_hash = case when v_pass then crypt(p_password, gen_salt('bf', 10)) else password_hash end,
           must_change = case when v_pass and id <> me.id then true else must_change end,
           failed_attempts = 0, locked_until = null
     where id = p_id returning * into u;
    if not found then raise exception 'El usuario no existe'; end if;
    if not u.active or v_pass then
        delete from app_sessions where user_id = u.id and token <> p_token;
    end if;
    return app_user_json(u);
end $$;

commit;
