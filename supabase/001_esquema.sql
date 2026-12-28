-- ============================================================================
-- Monedero RCHAO'S - esquema de Supabase
--
-- Seguridad: todas las tablas tienen RLS activado, sin politicas y sin permisos
-- para anon/authenticated. La app solo opera mediante las funciones app_*
-- (SECURITY DEFINER), que validan el token de sesion y el rol en el servidor.
--
-- Sincronizacion: cada fila lleva un numero de cambio (seq). El telefono envia
-- sus operaciones pendientes y pide todo lo posterior a su ultimo seq. Toda
-- escritura pasa por app_lock(), de modo que los seq se confirman en orden y
-- ningun telefono puede saltarse un cambio.
-- ============================================================================

create extension if not exists pgcrypto with schema extensions;

create sequence public.change_seq;

create table public.app_users (
    id              uuid primary key default gen_random_uuid(),
    name            text not null check (length(trim(name)) between 1 and 120),
    username        text not null unique check (username ~ '^[a-z0-9._-]{3,40}$'),
    password_hash   text not null,
    role            text not null check (role in ('master', 'operator')),
    active          boolean not null default true,
    must_change     boolean not null default false,
    failed_attempts int not null default 0,
    locked_until    timestamptz,
    created_at      timestamptz not null default now()
);

create table public.app_sessions (
    token      uuid primary key default gen_random_uuid(),
    user_id    uuid not null references public.app_users (id) on delete cascade,
    created_at timestamptz not null default now()
);
create index app_sessions_user_idx on public.app_sessions (user_id);

create table public.clients (
    id         uuid primary key,
    first_name text not null check (length(trim(first_name)) between 1 and 80),
    last_name  text not null check (length(trim(last_name)) between 1 and 80),
    active     boolean not null default true,
    created_by uuid references public.app_users (id),
    created_at timestamptz not null default now(),
    seq        bigint not null
);
create index clients_seq_idx on public.clients (seq);

-- El codigo es la clave primaria: una tarjeta no puede tener dos clientes, ni
-- reutilizarse despues de haber sido reemplazada.
create table public.cards (
    code        text primary key check (code ~ '^[A-Z0-9-]{4,64}$'),
    client_id   uuid not null references public.clients (id),
    active      boolean not null default true,
    assigned_by uuid references public.app_users (id),
    assigned_at timestamptz not null default now(),
    seq         bigint not null
);
create unique index cards_one_active_per_client on public.cards (client_id) where active;
create index cards_seq_idx on public.cards (seq);

create table public.movements (
    id          uuid primary key,
    client_id   uuid not null references public.clients (id),
    card_code   text,
    type        text not null check (type in ('in', 'out')),
    amount      numeric(14,2) not null check (amount > 0),
    note        text not null default '' check (length(note) <= 200),
    occurred_at timestamptz not null,
    created_by  uuid references public.app_users (id),
    synced_by   uuid references public.app_users (id),
    received_at timestamptz not null default now(),
    seq         bigint not null
);
create index movements_seq_idx on public.movements (seq);
create index movements_client_idx on public.movements (client_id, occurred_at desc);

create function public.app_set_seq() returns trigger
language plpgsql set search_path = public as $$
begin
    new.seq := nextval('public.change_seq');
    return new;
end $$;
create trigger clients_seq   before insert or update on public.clients   for each row execute function public.app_set_seq();
create trigger cards_seq     before insert or update on public.cards     for each row execute function public.app_set_seq();
create trigger movements_seq before insert or update on public.movements for each row execute function public.app_set_seq();

alter table public.app_users    enable row level security;
alter table public.app_sessions enable row level security;
alter table public.clients      enable row level security;
alter table public.cards        enable row level security;
alter table public.movements    enable row level security;
revoke all on public.app_users, public.app_sessions, public.clients, public.cards, public.movements
    from public, anon, authenticated;
revoke all on sequence public.change_seq from public, anon, authenticated;

-- ------------------------------------------------------- funciones internas --
create function public.app_lock() returns void
language sql set search_path = public as $$ select pg_advisory_xact_lock(727101) $$;

create function public.app_auth(p_token uuid) returns public.app_users
language plpgsql security definer set search_path = public, extensions as $$
declare u public.app_users;
begin
    select au.* into u from app_sessions s join app_users au on au.id = s.user_id
     where s.token = p_token and au.active;
    if not found then
        raise exception 'SESION_INVALIDA' using errcode = '28000';
    end if;
    return u;
end $$;

create function public.app_require_master(p_token uuid) returns public.app_users
language plpgsql security definer set search_path = public, extensions as $$
declare u public.app_users;
begin
    u := app_auth(p_token);
    if u.role <> 'master' then
        raise exception 'Solo la cuenta master puede hacer esto' using errcode = '42501';
    end if;
    return u;
end $$;

create function public.app_user_json(u public.app_users) returns jsonb
language sql immutable set search_path = public as $$
    select jsonb_build_object('id', u.id, 'name', u.name, 'username', u.username,
        'role', u.role, 'active', u.active, 'must_change', u.must_change)
$$;

create function public.app_check_password(p_password text) returns void
language plpgsql immutable set search_path = public as $$
begin
    if length(coalesce(p_password, '')) < 8 then
        raise exception 'La contraseña debe tener al menos 8 caracteres';
    end if;
    if octet_length(p_password) > 72 then
        raise exception 'La contraseña es demasiado larga';
    end if;
end $$;

create function public.app_check_username(p_username text) returns text
language plpgsql immutable set search_path = public as $$
declare v text := lower(trim(coalesce(p_username, '')));
begin
    if v !~ '^[a-z0-9._-]{3,40}$' then
        raise exception 'El usuario lleva de 3 a 40 letras sin acentos, números, punto o guion';
    end if;
    return v;
end $$;

create function public.app_ms(p timestamptz) returns bigint
language sql immutable set search_path = public as $$ select (extract(epoch from p) * 1000)::bigint $$;

-- La hora la pone el telefono; nunca se acepta una fecha futura.
create function public.app_at(p_ms text) returns timestamptz
language sql stable set search_path = public as $$
    select least(to_timestamp(coalesce(p_ms::bigint, public.app_ms(now())) / 1000.0), now())
$$;

-- ----------------------------------------------------------- API: acceso ----
create function public.app_status() returns jsonb
language sql security definer set search_path = public as $$
    select jsonb_build_object('has_users', exists (select 1 from app_users))
$$;

-- El primer usuario es el master. Despues esta funcion queda bloqueada.
create function public.app_register_first(p_name text, p_username text, p_password text) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare u public.app_users; tok uuid; v_username text;
begin
    perform app_lock();
    if exists (select 1 from app_users) then raise exception 'La cuenta master ya existe'; end if;
    if length(trim(coalesce(p_name, ''))) = 0 then raise exception 'Escribe el nombre'; end if;
    v_username := app_check_username(p_username);
    perform app_check_password(p_password);
    insert into app_users (name, username, password_hash, role)
    values (trim(p_name), v_username, crypt(p_password, gen_salt('bf', 10)), 'master') returning * into u;
    insert into app_sessions (user_id) values (u.id) returning token into tok;
    return jsonb_build_object('token', tok, 'user', app_user_json(u));
end $$;

-- Devuelve {"error": ...} en vez de lanzar excepcion: una excepcion desharia
-- el contador de intentos fallidos.
create function public.app_login(p_username text, p_password text, p_old_token uuid default null) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare u public.app_users; tok uuid;
begin
    select * into u from app_users where username = lower(trim(coalesce(p_username, ''))) for update;
    if not found then
        perform crypt(coalesce(p_password, ''), gen_salt('bf', 10));
        return jsonb_build_object('error', 'Usuario o contraseña incorrectos');
    end if;
    if u.locked_until > now() then
        return jsonb_build_object('error', 'Demasiados intentos. Prueba de nuevo en unos minutos.');
    end if;
    if u.password_hash <> crypt(coalesce(p_password, ''), u.password_hash) then
        update app_users set
            failed_attempts = case when failed_attempts >= 7 then 0 else failed_attempts + 1 end,
            locked_until    = case when failed_attempts >= 7 then now() + interval '5 minutes' end
         where id = u.id;
        return jsonb_build_object('error', 'Usuario o contraseña incorrectos');
    end if;
    if not u.active then
        return jsonb_build_object('error', 'Esta cuenta está desactivada');
    end if;
    update app_users set failed_attempts = 0, locked_until = null where id = u.id;
    delete from app_sessions where token = p_old_token and user_id = u.id;
    insert into app_sessions (user_id) values (u.id) returning token into tok;
    return jsonb_build_object('token', tok, 'user', app_user_json(u));
end $$;

create function public.app_change_password(p_token uuid, p_current text, p_new text) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare u public.app_users;
begin
    u := app_auth(p_token);
    if u.password_hash <> crypt(coalesce(p_current, ''), u.password_hash) then
        raise exception 'La contraseña actual no es correcta';
    end if;
    perform app_check_password(p_new);
    if p_new = p_current then raise exception 'Elige una contraseña distinta de la actual'; end if;
    update app_users set password_hash = crypt(p_new, gen_salt('bf', 10)), must_change = false
     where id = u.id returning * into u;
    delete from app_sessions where user_id = u.id and token <> p_token;
    return app_user_json(u);
end $$;

-- --------------------------------------------------------- API: usuarios ----
create function public.app_list_users(p_token uuid) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
begin
    perform app_require_master(p_token);
    return (select coalesce(jsonb_agg(app_user_json(x) order by x.active desc, (x.role = 'master') desc, x.name), '[]'::jsonb)
              from app_users x);
end $$;

-- p_id nulo crea el usuario; si no, lo modifica. La contrasena es opcional al modificar.
create function public.app_save_user(p_token uuid, p_id uuid, p_name text, p_username text,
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
        raise exception 'No puedes quitarte el rol master ni desactivar tu propia cuenta';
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

-- --------------------------------------------------- API: sincronizacion ----
-- Aplica una operacion. Repetirla no tiene efecto (la red puede cortarse tras
-- aplicarla y antes de que el telefono reciba la respuesta).
create function public.app_apply_op(u public.app_users, op jsonb) returns void
language plpgsql security definer set search_path = public, extensions as $$
declare
    d jsonb := op -> 'data'; v_client uuid; v_code text; v_owner uuid; v_by uuid := u.id;
begin
    -- Solo el master puede enviar operaciones hechas por otro usuario del mismo telefono.
    if u.role = 'master' and op ->> 'by' is not null then
        select id into v_by from app_users where id = (op ->> 'by')::uuid;
        v_by := coalesce(v_by, u.id);
    end if;

    case op ->> 'type'
    when 'client_create' then
        insert into clients (id, first_name, last_name, created_by, created_at)
        values ((d ->> 'id')::uuid, trim(d ->> 'first_name'), trim(d ->> 'last_name'), v_by, app_at(d ->> 'at'))
        on conflict (id) do nothing;

    when 'client_update' then
        if u.role <> 'master' then raise exception 'Solo la cuenta master puede modificar clientes'; end if;
        update clients set first_name = trim(d ->> 'first_name'), last_name = trim(d ->> 'last_name'),
               active = (d ->> 'active')::boolean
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
        -- No se rechaza un retiro que deje saldo negativo: el consumo ya ocurrio en
        -- un telefono sin conexion. Queda visible para que el master lo resuelva.
        insert into movements (id, client_id, card_code, type, amount, note, occurred_at, created_by, synced_by)
        values ((d ->> 'id')::uuid, (d ->> 'client_id')::uuid, d ->> 'card_code', d ->> 'type',
                (d ->> 'cents')::bigint / 100.0, left(coalesce(trim(d ->> 'note'), ''), 200),
                app_at(d ->> 'at'), v_by, u.id)
        on conflict (id) do nothing;

    else raise exception 'Operación desconocida';
    end case;
end $$;

create function public.app_sync(p_token uuid, p_ops jsonb default '[]', p_cursor bigint default 0, p_limit int default 1000)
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
        'clients', (select coalesce(jsonb_agg(jsonb_build_object('id', id, 'first_name', first_name, 'last_name', last_name,
                'active', active, 'created_at', app_ms(created_at))), '[]') from clients where seq > p_cursor and seq <= v_to),
        'cards', (select coalesce(jsonb_agg(jsonb_build_object('code', code, 'client_id', client_id, 'active', active,
                'assigned_at', app_ms(assigned_at))), '[]') from cards where seq > p_cursor and seq <= v_to),
        'movements', (select coalesce(jsonb_agg(jsonb_build_object('id', m.id, 'client_id', m.client_id, 'card_code', m.card_code,
                'type', m.type, 'cents', (m.amount * 100)::bigint, 'note', m.note, 'at', app_ms(m.occurred_at),
                'by', coalesce(a.name, ''))), '[]')
              from movements m left join app_users a on a.id = m.created_by where m.seq > p_cursor and m.seq <= v_to));
end $$;

-- ------------------------------------------------------------- permisos -----
revoke all on all functions in schema public from public, anon, authenticated;
grant execute on function
    public.app_status(), public.app_register_first(text, text, text), public.app_login(text, text, uuid),
    public.app_change_password(uuid, text, text), public.app_list_users(uuid),
    public.app_save_user(uuid, uuid, text, text, text, boolean, text),
    public.app_sync(uuid, jsonb, bigint, int)
  to anon, authenticated;
