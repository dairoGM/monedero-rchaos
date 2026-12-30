-- ============================================================================
-- Mi Monedero (proyecto Monedero-RChaos-Cliente): el cliente consulta su saldo con su tarjeta y
-- su PIN, sin iniciar sesion. Se aplica despues de 013. Solo añade: no cambia ningun dato ni las
-- funciones que usa esta app.
-- ============================================================================
begin;

-- Intentos fallidos de cada cliente. Va aparte de clients para no tocar su seq: si no, cada
-- consulta se descargaria en todos los telefonos.
create table public.client_access (
    client_id    uuid primary key references public.clients (id) on delete cascade,
    failed       int not null default 0,
    locked_until timestamptz
);
alter table public.client_access enable row level security;
revoke all on public.client_access from public, anon, authenticated;

-- Un PIN nuevo empieza sin intentos fallidos: quien lo olvido lo cambia en la tienda y ya puede entrar.
create function public.app_reset_access() returns trigger
language plpgsql security definer set search_path = public, extensions as $$
begin
    delete from client_access where client_id = new.id;
    return new;
end $$;
revoke all on function public.app_reset_access() from public, anon, authenticated;
create trigger clients_pin after update of pin on public.clients
    for each row when (old.pin is distinct from new.pin) execute function public.app_reset_access();

-- Los fallos se devuelven, no se lanzan: una excepcion desharia la cuenta de intentos. No usa
-- app_lock: quien pruebe codigos no puede frenar los cobros. No envia notas, empleados ni PIN.
create function public.app_client_view(p_code text, p_pin text) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare c public.clients; a public.client_access; v_code text := upper(trim(coalesce(p_code, '')));
begin
    select cl.* into c from cards k join clients cl on cl.id = k.client_id
     where k.code = v_code and k.active and cl.active;
    if not found then return jsonb_build_object('status', 'inactive'); end if;
    if c.pin is null then return jsonb_build_object('status', 'no_pin'); end if;

    -- La fila bloqueada pone en cola los intentos simultaneos con la misma tarjeta.
    insert into client_access (client_id) values (c.id) on conflict (client_id) do nothing;
    select * into a from client_access where client_id = c.id for update;
    if a.locked_until > now() then
        return jsonb_build_object('status', 'locked', 'minutes', ceil(extract(epoch from a.locked_until - now()) / 60)::int);
    end if;

    if c.pin is distinct from p_pin then
        a.failed := a.failed + 1;
        -- Cada 5 fallos seguidos, una pausa: 15 minutos, 30, 1 hora... hasta 24 horas.
        a.locked_until := case when a.failed % 5 = 0 then now() + least(15 * 2 ^ least(a.failed / 5 - 1, 10), 1440) * interval '1 minute' end;
        update client_access set failed = a.failed, locked_until = a.locked_until where client_id = c.id;
        if a.locked_until is not null then
            return jsonb_build_object('status', 'locked', 'minutes', ceil(extract(epoch from a.locked_until - now()) / 60)::int);
        end if;
        return jsonb_build_object('status', 'wrong', 'left', 5 - a.failed % 5);
    end if;
    update client_access set failed = 0, locked_until = null where client_id = c.id;

    return jsonb_build_object('status', 'ok', 'view', jsonb_build_object(
        'name', c.first_name || ' ' || c.last_name, 'since', app_ms(c.created_at), 'now', app_ms(now()),
        'balance', (select coalesce(sum(case when type = 'in' then amount else -amount end) * 100, 0)::bigint from movements where client_id = c.id),
        'movements', (select coalesce(jsonb_agg(jsonb_build_object('id', id, 'type', type, 'cents', (amount * 100)::bigint, 'at', app_ms(occurred_at),
                'balance', (total * 100)::bigint, 'usd_cents', (usd * 100)::bigint, 'rate_cents', (rate * 100)::bigint, 'fee_bp', (fee_pct * 100)::int) order by occurred_at desc, id desc), '[]')
              from (select *, sum(case when type = 'in' then amount else -amount end) over (order by occurred_at, id) as total
                      from movements where client_id = c.id order by occurred_at desc, id desc limit 1000) m)));
end $$;
revoke all on function public.app_client_view(text, text) from public, anon, authenticated;
grant execute on function public.app_client_view(text, text) to anon, authenticated;

commit;
