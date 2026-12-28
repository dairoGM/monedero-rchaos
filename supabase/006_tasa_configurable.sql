-- ============================================================================
-- 1.5.0: la tasa de cambio tambien se configura. Aparece ya escrita al asignar una
-- tarjeta nueva y se puede cambiar en cada asignacion.
-- Se aplica despues de 005. No cambia ningun dato existente.
-- ============================================================================
begin;

-- Nula hasta que el master la configure: no hay un valor por defecto razonable.
alter table public.app_settings add column rate numeric(10,2) check (rate > 0);

create function public.app_settings_json() returns jsonb
language sql stable security definer set search_path = public, extensions as $$
    select jsonb_build_object('opening_fee_bp', (opening_fee_pct * 100)::int, 'opening_usd_cents', (opening_usd * 100)::bigint,
                              'rate_cents', (rate * 100)::bigint) from app_settings
$$;
revoke all on function public.app_settings_json() from public, anon, authenticated;

-- Una app anterior a la 1.5.0 no envia la tasa: se conserva la que hubiera.
drop function public.app_save_settings(uuid, int, bigint);
create function public.app_save_settings(p_token uuid, p_opening_fee_bp int, p_opening_usd_cents bigint, p_rate_cents bigint default null) returns jsonb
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
    if p_rate_cents not between 1 and 9999999999 then
        raise exception 'La tasa de cambio debe ser mayor que cero';
    end if;
    update app_settings set opening_fee_pct = p_opening_fee_bp / 100.0, opening_usd = p_opening_usd_cents / 100.0,
           rate = coalesce(p_rate_cents / 100.0, rate), updated_by = me.id, updated_at = now();
    return app_settings_json();
end $$;
revoke all on function public.app_save_settings(uuid, int, bigint, bigint) from public, anon, authenticated;
grant execute on function public.app_save_settings(uuid, int, bigint, bigint) to anon, authenticated;

-- Igual que en 005; solo cambia de donde sale 'settings'.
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
                'phone', phone, 'whatsapp', whatsapp,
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
