-- ============================================================================
-- 1.3.0: el saldo va en CUP. Las asignaciones se cobran en USD y se convierten con
-- la tasa de cambio de ese momento. Al abrir una tarjeta se descuenta ademas un
-- porcentaje de apertura. El master configura el importe inicial y el porcentaje que
-- aparecen por defecto.
-- Se aplica despues de 003.
--
-- Una app anterior a la 1.3.0 ya no puede asignar saldo: enviaria el importe sin
-- tasa y se guardarian USD como si fueran CUP. El servidor lo rechaza con un aviso.
-- ============================================================================
begin;

-- Nulos en los retiros y en los movimientos anteriores a esta version.
-- fee_pct solo tiene valor en la apertura de una tarjeta (puede ser 0).
alter table public.movements
    add column usd     numeric(12,2) check (usd > 0),
    add column rate    numeric(10,2) check (rate > 0),
    add column fee_pct numeric(5,2)  check (fee_pct >= 0 and fee_pct < 100);

-- Una sola fila.
create table public.app_settings (
    id              boolean primary key default true check (id),
    opening_fee_pct numeric(5,2) not null default 5 check (opening_fee_pct >= 0 and opening_fee_pct < 100),
    opening_usd     numeric(12,2) not null default 50 check (opening_usd > 0),
    updated_by      uuid references public.app_users (id),
    updated_at      timestamptz not null default now()
);
insert into public.app_settings default values;
alter table public.app_settings enable row level security;
revoke all on public.app_settings from public, anon, authenticated;

create function public.app_save_settings(p_token uuid, p_opening_fee_bp int, p_opening_usd_cents bigint) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare me public.app_users;
begin
    me := app_require_master(p_token);
    if p_opening_fee_bp is null or p_opening_fee_bp not between 0 and 9999 then
        raise exception 'El porcentaje de apertura debe estar entre 0 y 99.99';
    end if;
    if p_opening_usd_cents is null or p_opening_usd_cents not between 1 and 9999999999 then
        raise exception 'El importe inicial debe ser mayor que cero';
    end if;
    update app_settings set opening_fee_pct = p_opening_fee_bp / 100.0, opening_usd = p_opening_usd_cents / 100.0, updated_by = me.id, updated_at = now();
    return jsonb_build_object('opening_fee_bp', p_opening_fee_bp, 'opening_usd_cents', p_opening_usd_cents);
end $$;
revoke all on function public.app_save_settings(uuid, int, bigint) from public, anon, authenticated;
grant execute on function public.app_save_settings(uuid, int, bigint) to anon, authenticated;

create or replace function public.app_apply_op(u public.app_users, op jsonb) returns void
language plpgsql security definer set search_path = public, extensions as $$
declare
    d jsonb := op -> 'data'; v_client uuid; v_code text; v_owner uuid; v_by uuid := u.id; v_balance numeric;
    v_amount numeric; v_usd numeric; v_rate numeric; v_fee numeric;
begin
    -- Solo el master puede enviar operaciones hechas por otro usuario del mismo telefono.
    if u.role = 'master' and op ->> 'by' is not null then
        select id into v_by from app_users where id = (op ->> 'by')::uuid;
        v_by := coalesce(v_by, u.id);
    end if;

    case op ->> 'type'
    when 'client_create' then
        insert into clients (id, first_name, last_name, phone, whatsapp, created_by, created_at)
        values ((d ->> 'id')::uuid, trim(d ->> 'first_name'), trim(d ->> 'last_name'),
                coalesce(d ->> 'phone', ''), coalesce(d ->> 'whatsapp', ''), v_by, app_at(d ->> 'at'))
        on conflict (id) do nothing;

    when 'client_update' then
        if u.role <> 'master' then raise exception 'Solo la cuenta master puede modificar clientes'; end if;
        update clients set first_name = trim(d ->> 'first_name'), last_name = trim(d ->> 'last_name'),
               active = (d ->> 'active')::boolean,
               -- La version 1.0 de la app no envia estos datos: no se deben borrar.
               phone = coalesce(d ->> 'phone', phone), whatsapp = coalesce(d ->> 'whatsapp', whatsapp)
         where id = (d ->> 'id')::uuid;
        if not found then raise exception 'El cliente no existe'; end if;

    when 'card_assign' then
        v_client := (d ->> 'client_id')::uuid;
        v_code := upper(trim(d ->> 'code'));
        if not exists (select 1 from clients where id = v_client) then raise exception 'El cliente no existe'; end if;
        select client_id into v_owner from cards where code = v_code;
        if found then
            if v_owner = v_client then return; end if;
            raise exception 'La tarjeta % ya pertenece a %', v_code,
                (select first_name || ' ' || last_name from clients where id = v_owner);
        end if;
        if u.role <> 'master' and exists (select 1 from cards where client_id = v_client and active) then
            raise exception 'Solo la cuenta master puede cambiar la tarjeta de un cliente';
        end if;
        update cards set active = false where client_id = v_client and active;
        insert into cards (code, client_id, assigned_by, assigned_at) values (v_code, v_client, v_by, app_at(d ->> 'at'));

    when 'movement' then
        if exists (select 1 from movements where id = (d ->> 'id')::uuid) then return; end if;
        v_amount := (d ->> 'cents')::bigint / 100.0;
        -- Las asignaciones se cobran en USD y se acreditan en CUP. El servidor repite la
        -- cuenta: primero se quita el % de apertura, redondeado al centavo de USD.
        if d ->> 'type' = 'in' then
            v_usd := (d ->> 'usd_cents')::bigint / 100.0;
            v_rate := (d ->> 'rate_cents')::bigint / 100.0;
            v_fee := (d ->> 'fee_bp')::int / 100.0;
            if v_usd is null or v_rate is null then
                raise exception 'Actualiza la aplicación: ahora las asignaciones llevan el importe en USD y la tasa de cambio';
            end if;
            if v_amount <> round((v_usd - round(v_usd * coalesce(v_fee, 0) / 100, 2)) * v_rate, 2) then
                raise exception 'El saldo no coincide con el importe y la tasa de cambio';
            end if;
        end if;
        -- strict: el telefono tiene conexion y espera la respuesta antes de dar el
        -- retiro por hecho. app_lock() pone en fila a los telefonos, asi que dos
        -- retiros a la vez no pueden gastar el mismo saldo.
        if (d ->> 'strict')::boolean and d ->> 'type' = 'out' then
            select coalesce(sum(case when type = 'in' then amount else -amount end), 0) into v_balance
              from movements where client_id = (d ->> 'client_id')::uuid;
            if v_balance < v_amount then
                raise exception 'Saldo insuficiente. Disponible: % CUP', to_char(v_balance, 'FM999,999,999,990.00');
            end if;
        end if;
        -- Sin strict no se rechaza un retiro que deje saldo negativo: el consumo ya
        -- ocurrio en un telefono sin conexion. Queda visible para que el master lo resuelva.
        insert into movements (id, client_id, card_code, type, amount, usd, rate, fee_pct, note, occurred_at, created_by, synced_by)
        values ((d ->> 'id')::uuid, (d ->> 'client_id')::uuid, d ->> 'card_code', d ->> 'type',
                v_amount, v_usd, v_rate, v_fee, left(coalesce(trim(d ->> 'note'), ''), 200),
                app_at(d ->> 'at'), v_by, u.id)
        on conflict (id) do nothing;

    else raise exception 'Operación desconocida';
    end case;
end $$;

create or replace function public.app_sync(p_token uuid, p_ops jsonb default '[]', p_cursor bigint default 0, p_limit int default 1000)
returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare
    u public.app_users; op jsonb; results jsonb := '[]'; v_to bigint; v_max bigint;
    lim int := least(greatest(coalesce(p_limit, 1000), 1), 2000);
begin
    perform app_lock();
    u := app_auth(p_token);
    for op in select value from jsonb_array_elements(coalesce(p_ops, '[]')) loop
        begin
            perform app_apply_op(u, op);
            results := results || jsonb_build_object('id', op ->> 'id', 'ok', true);
        exception
            -- Rechazo definitivo. Cualquier otro error aborta la llamada y el telefono reintenta.
            when raise_exception then
                results := results || jsonb_build_object('id', op ->> 'id', 'ok', false, 'error', sqlerrm);
            when data_exception or integrity_constraint_violation then
                results := results || jsonb_build_object('id', op ->> 'id', 'ok', false, 'error', 'Datos no válidos');
        end;
    end loop;

    select max(s), max(t) into v_to, v_max from (
        select x.s, null::bigint as t from (
            (select seq as s from clients   where seq > p_cursor order by seq limit lim) union all
            (select seq      from cards     where seq > p_cursor order by seq limit lim) union all
            (select seq      from movements where seq > p_cursor order by seq limit lim)
            order by s limit lim) x
        union all
        select null, greatest((select max(seq) from clients), (select max(seq) from cards), (select max(seq) from movements))
    ) y;
    v_to := coalesce(v_to, p_cursor);

    return jsonb_build_object(
        'user', app_user_json(u), 'results', results, 'cursor', v_to, 'more', coalesce(v_max, 0) > v_to,
        'settings', (select jsonb_build_object('opening_fee_bp', (opening_fee_pct * 100)::int, 'opening_usd_cents', (opening_usd * 100)::bigint) from app_settings),
        'clients', (select coalesce(jsonb_agg(jsonb_build_object('id', id, 'first_name', first_name, 'last_name', last_name,
                'phone', phone, 'whatsapp', whatsapp,
                'active', active, 'created_at', app_ms(created_at))), '[]') from clients where seq > p_cursor and seq <= v_to),
        'cards', (select coalesce(jsonb_agg(jsonb_build_object('code', code, 'client_id', client_id, 'active', active,
                'assigned_at', app_ms(assigned_at))), '[]') from cards where seq > p_cursor and seq <= v_to),
        'movements', (select coalesce(jsonb_agg(jsonb_build_object('id', m.id, 'client_id', m.client_id, 'card_code', m.card_code,
                'type', m.type, 'cents', (m.amount * 100)::bigint,
                'usd_cents', (m.usd * 100)::bigint, 'rate_cents', (m.rate * 100)::bigint, 'fee_bp', (m.fee_pct * 100)::int, 'note', m.note, 'at', app_ms(m.occurred_at),
                'by', coalesce(a.name, ''))), '[]')
              from movements m left join app_users a on a.id = m.created_by where m.seq > p_cursor and m.seq <= v_to));
end $$;

commit;
