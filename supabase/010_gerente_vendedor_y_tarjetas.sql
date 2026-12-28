-- ============================================================================
-- 1.8.0: los roles pasan a llamarse Gerente y Vendedor, el vendedor solo retira saldo
-- y el gerente genera las tarjetas desde la app. Se aplica despues de 009.
--
-- En la base siguen siendo 'master' (gerente) y 'operator' (vendedor): asi las cuentas
-- y las sesiones que ya existen no cambian.
--
-- ANTES DE APLICARLO, todos los telefonos deben estar sincronizados: las altas y las
-- asignaciones de saldo que un vendedor tenga en espera se rechazarian.
-- ============================================================================
begin;

-- ---------------------------------------------------------- textos del rol --
-- Solo cambian los mensajes: se toma la funcion tal como esta y se sustituye el texto.
do $do$
declare x record; f text;
begin
    for x in select * from (values
        ('public.app_require_master(uuid)', 'Solo la cuenta master puede', 'Solo el gerente puede'),
        ('public.app_register_first(text, text, text)', 'La cuenta master ya existe', 'La cuenta del gerente ya existe'),
        ('public.app_save_user(uuid, uuid, text, text, text, boolean, text)', 'quitarte el rol master', 'quitarte el rol de gerente')
    ) as t(fn, antes, despues) loop
        f := pg_get_functiondef(x.fn::regprocedure);
        if position(x.antes in f) = 0 then raise exception 'Texto no encontrado en %', x.fn; end if;
        execute replace(f, x.antes, x.despues);
    end loop;
end $do$;

-- ------------------------------------------------------ permisos por rol ----
-- Igual que en 007, pero el vendedor solo puede enviar retiros. Lo que ya se aplico se
-- sigue aceptando sin efecto, por si se perdio la respuesta.
create or replace function public.app_apply_op(u public.app_users, op jsonb) returns void
language plpgsql security definer set search_path = public, extensions as $$
declare
    d jsonb := op -> 'data'; v_client uuid; v_code text; v_owner uuid; v_by uuid := u.id; v_balance numeric;
    v_amount numeric; v_usd numeric; v_rate numeric; v_fee numeric;
begin
    -- Solo el gerente puede enviar operaciones hechas por otro usuario del mismo telefono.
    if u.role = 'master' and op ->> 'by' is not null then
        select id into v_by from app_users where id = (op ->> 'by')::uuid;
        v_by := coalesce(v_by, u.id);
    end if;

    case op ->> 'type'
    when 'client_create' then
        if u.role <> 'master' and not exists (select 1 from clients where id = (d ->> 'id')::uuid) then raise exception 'Solo el gerente puede registrar clientes'; end if;
        insert into clients (id, first_name, last_name, phone, whatsapp, pin, created_by, created_at)
        values ((d ->> 'id')::uuid, trim(d ->> 'first_name'), trim(d ->> 'last_name'),
                coalesce(d ->> 'phone', ''), coalesce(d ->> 'whatsapp', ''), nullif(d ->> 'pin', ''), v_by, app_at(d ->> 'at'))
        on conflict (id) do nothing;

    when 'client_update' then
        if u.role <> 'master' then raise exception 'Solo el gerente puede modificar clientes'; end if;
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
        if u.role <> 'master' then raise exception 'Solo el gerente puede eliminar clientes'; end if;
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
        if u.role <> 'master' then raise exception 'Solo el gerente puede asignar tarjetas'; end if;
        update cards set active = false where client_id = v_client and active;
        insert into cards (code, client_id, assigned_by, assigned_at) values (v_code, v_client, v_by, app_at(d ->> 'at'));

    when 'movement' then
        if exists (select 1 from movements where id = (d ->> 'id')::uuid) then return; end if;
        if u.role <> 'master' and d ->> 'type' <> 'out' then raise exception 'Solo el gerente puede asignar saldo'; end if;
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
        -- ocurrio en un telefono sin conexion. Queda visible para que el gerente lo resuelva.
        insert into movements (id, client_id, card_code, type, amount, usd, rate, fee_pct, note, occurred_at, created_by, synced_by)
        values ((d ->> 'id')::uuid, (d ->> 'client_id')::uuid, d ->> 'card_code', d ->> 'type',
                v_amount, v_usd, v_rate, v_fee, left(coalesce(trim(d ->> 'note'), ''), 200),
                app_at(d ->> 'at'), v_by, u.id)
        on conflict (id) do nothing;

    else raise exception 'Operación desconocida';
    end case;
end $$;

-- ----------------------------------------------------- tarjetas generadas --
-- Lista de lo que se ha generado para imprimir. La tabla cards sigue siendo la de las
-- tarjetas asignadas: una tarjeta puede estar en las dos.
create table public.issued_cards (
    code       text primary key check (code ~ '^RC-[0-9]{6}-[A-Z0-9]{4}$'),
    number     int not null unique,
    created_by uuid references public.app_users (id),
    created_at timestamptz not null default now(),
    printed_at timestamptz,
    printed_by uuid references public.app_users (id)
);
alter table public.issued_cards enable row level security;
revoke all on public.issued_cards from public, anon, authenticated;

create function public.app_issued_json() returns jsonb
language sql stable security definer set search_path = public, extensions as $$
    select coalesce(jsonb_agg(jsonb_build_object('code', i.code, 'created_at', app_ms(i.created_at), 'printed_at', app_ms(i.printed_at),
               'client', p.first_name || ' ' || p.last_name, 'retired', c.code is not null and not c.active) order by i.number desc), '[]'::jsonb)
      from issued_cards i left join cards c on c.code = i.code left join clients p on p.id = c.client_id
$$;

create function public.app_list_cards(p_token uuid) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
begin
    perform app_require_master(p_token);
    return app_issued_json();
end $$;

-- Genera p_count tarjetas con numeros seguidos y 4 caracteres al azar, que impiden
-- adivinar un codigo a partir de otro. Devuelve los codigos nuevos.
create function public.app_create_cards(p_token uuid, p_count int) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare
    me public.app_users; v_first int; v_code text; v_new jsonb := '[]'; b bytea;
    abc constant text := '23456789ABCDEFGHJKMNPQRSTUVWXYZ'; -- sin 0/O ni 1/I/L
begin
    perform app_lock();
    me := app_require_master(p_token);
    if p_count is null or p_count not between 1 and 500 then raise exception 'Se pueden generar de 1 a 500 tarjetas a la vez'; end if;
    -- Del 1 al 100 son del primer lote de imprenta, hecho fuera de la app. Del 999000 en
    -- adelante son tarjetas de prueba.
    select 1 + greatest(100, (select max(number) from issued_cards),
                        (select max(substr(code, 4, 6)::int) from cards where code ~ '^RC-[0-9]{6}-[A-Z0-9]{4}$' and code < 'RC-999000')) into v_first;
    if v_first + p_count > 999000 then raise exception 'No quedan números de tarjeta'; end if;
    for i in v_first .. v_first + p_count - 1 loop
        b := gen_random_bytes(8);
        v_code := 'RC-' || lpad(i::text, 6, '0') || '-';
        for k in 0 .. 3 loop
            v_code := v_code || substr(abc, 1 + (get_byte(b, 2 * k) * 256 + get_byte(b, 2 * k + 1)) % length(abc), 1);
        end loop;
        insert into issued_cards (code, number, created_by) values (v_code, i, me.id);
        v_new := v_new || to_jsonb(v_code);
    end loop;
    return v_new;
end $$;

-- Marca como impresas, o quita la marca. Devuelve la lista completa.
create function public.app_mark_cards(p_token uuid, p_codes jsonb, p_printed boolean) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare me public.app_users;
begin
    me := app_require_master(p_token);
    update issued_cards set printed_at = case when p_printed then coalesce(printed_at, now()) end,
                            printed_by = case when p_printed then coalesce(printed_by, me.id) end
     where code in (select jsonb_array_elements_text(p_codes));
    return app_issued_json();
end $$;

revoke all on function public.app_issued_json(), public.app_list_cards(uuid), public.app_create_cards(uuid, int),
    public.app_mark_cards(uuid, jsonb, boolean) from public, anon, authenticated;
grant execute on function public.app_list_cards(uuid), public.app_create_cards(uuid, int), public.app_mark_cards(uuid, jsonb, boolean)
    to anon, authenticated;

commit;
