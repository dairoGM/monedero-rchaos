-- ============================================================================
-- 1.6.0: PIN de 4 numeros por cliente. Lo genera la app al asignar la tarjeta y sirve
-- para que quien atiende compruebe de quien es. No interviene en los retiros, por eso
-- se guarda legible: hay que poder verlo en la ficha.
-- Se aplica despues de 006. No cambia ningun dato existente.
--
-- Dos telefonos sin conexion pueden coincidir en un PIN: no se rechaza, porque se
-- perderia el alta del cliente por un dato que el master puede cambiar despues.
-- ============================================================================
begin;

-- Nulo en los clientes anteriores y en los que cree una app anterior a la 1.6.0.
alter table public.clients add column pin text check (pin ~ '^[0-9]{4}$');

-- Igual que en 005, mas el PIN.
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
        insert into clients (id, first_name, last_name, phone, whatsapp, pin, created_by, created_at)
        values ((d ->> 'id')::uuid, trim(d ->> 'first_name'), trim(d ->> 'last_name'),
                coalesce(d ->> 'phone', ''), coalesce(d ->> 'whatsapp', ''), nullif(d ->> 'pin', ''), v_by, app_at(d ->> 'at'))
        on conflict (id) do nothing;

    when 'client_update' then
        if u.role <> 'master' then raise exception 'Solo la cuenta master puede modificar clientes'; end if;
        if exists (select 1 from clients where id = (d ->> 'id')::uuid and deleted) then raise exception 'El cliente fue eliminado'; end if;
        update clients set first_name = trim(d ->> 'first_name'), last_name = trim(d ->> 'last_name'),
               active = (d ->> 'active')::boolean,
               -- Las versiones anteriores de la app no envian estos datos: no se deben borrar.
               phone = coalesce(d ->> 'phone', phone), whatsapp = coalesce(d ->> 'whatsapp', whatsapp),
               pin = coalesce(nullif(d ->> 'pin', ''), pin)
         where id = (d ->> 'id')::uuid;
        if not found then raise exception 'El cliente no existe'; end if;

    -- El cliente y sus movimientos se conservan ocultos: hubo dinero de por medio. Sus
    -- tarjetas se borran, y con eso se pueden asignar otra vez.
    when 'client_delete' then
        if u.role <> 'master' then raise exception 'Solo la cuenta master puede eliminar clientes'; end if;
        v_client := (d ->> 'id')::uuid;
        if not exists (select 1 from clients where id = v_client) then raise exception 'El cliente no existe'; end if;
        delete from cards where client_id = v_client;
        update clients set deleted = true, active = false, deleted_by = v_by, deleted_at = app_at(d ->> 'at') where id = v_client and not deleted;

    when 'card_assign' then
        v_client := (d ->> 'client_id')::uuid;
        v_code := upper(trim(d ->> 'code'));
        if not exists (select 1 from clients where id = v_client) then raise exception 'El cliente no existe'; end if;
        if exists (select 1 from clients where id = v_client and deleted) then raise exception 'El cliente fue eliminado'; end if;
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
        if exists (select 1 from clients where id = (d ->> 'client_id')::uuid and deleted) then raise exception 'El cliente fue eliminado'; end if;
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

-- Igual que en 006, mas el PIN.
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
        'settings', app_settings_json(),
        'clients', (select coalesce(jsonb_agg(jsonb_build_object('id', id, 'first_name', first_name, 'last_name', last_name,
                'phone', phone, 'whatsapp', whatsapp, 'pin', pin,
                'active', active, 'deleted', deleted, 'created_at', app_ms(created_at))), '[]') from clients where seq > p_cursor and seq <= v_to),
        'cards', (select coalesce(jsonb_agg(jsonb_build_object('code', code, 'client_id', client_id, 'active', active,
                'assigned_at', app_ms(assigned_at))), '[]') from cards where seq > p_cursor and seq <= v_to),
        'movements', (select coalesce(jsonb_agg(jsonb_build_object('id', m.id, 'client_id', m.client_id, 'card_code', m.card_code,
                'type', m.type, 'cents', (m.amount * 100)::bigint,
                'usd_cents', (m.usd * 100)::bigint, 'rate_cents', (m.rate * 100)::bigint, 'fee_bp', (m.fee_pct * 100)::int, 'note', m.note, 'at', app_ms(m.occurred_at),
                'by', coalesce(a.name, ''))), '[]')
              from movements m left join app_users a on a.id = m.created_by where m.seq > p_cursor and m.seq <= v_to));
end $$;

commit;
