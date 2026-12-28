-- ============================================================================
-- 1.2.0: usuarios conectados. La app abierta avisa cada 30 segundos; al cerrarla
-- o salir de la sesion avisa de que se va. Si el telefono se queda sin red o se
-- apaga, deja de contar como conectado a los 90 segundos. Se aplica despues de 002.
-- ============================================================================
begin;

alter table public.app_users    add column last_seen_at timestamptz;
-- Va por sesion: quien usa dos telefonos sigue conectado aunque cierre uno.
alter table public.app_sessions add column online_at    timestamptz;

create function public.app_presence(p_token uuid, p_online boolean) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare u public.app_users;
begin
    u := app_auth(p_token);
    update app_sessions set online_at = case when p_online then now() end where token = p_token;
    update app_users set last_seen_at = now() where id = u.id;
    return '{}'::jsonb;
end $$;

-- seen_ago va en segundos y no como fecha: no depende del reloj del telefono.
create or replace function public.app_list_users(p_token uuid) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
begin
    perform app_require_master(p_token);
    return (select coalesce(jsonb_agg(app_user_json(x) || jsonb_build_object(
                'online', x.active and exists (select 1 from app_sessions s where s.user_id = x.id and s.online_at > now() - interval '90 seconds'),
                'seen_ago', extract(epoch from now() - x.last_seen_at)::bigint)
                order by x.active desc, (x.role = 'master') desc, x.name), '[]'::jsonb)
              from app_users x);
end $$;

revoke all on function public.app_presence(uuid, boolean) from public, anon, authenticated;
grant execute on function public.app_presence(uuid, boolean) to anon, authenticated;

commit;
