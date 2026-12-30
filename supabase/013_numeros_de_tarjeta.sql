-- ============================================================================
-- 1.8.7: un numero de tarjeta no se repite nunca, aunque se borren tarjetas o clientes.
-- Se aplica despues de 012. No cambia ninguna tarjeta.
--
-- Antes el siguiente numero salia de las tarjetas guardadas: al borrarlas, la cuenta volvia
-- atras. Si ya se borraron tarjetas impresas, hay que adelantar el contador a mano:
--   select setval('public.card_number_seq', <ultimo numero impreso>);
-- ============================================================================
begin;
select public.app_lock();

-- Ultimo numero usado. Solo avanza. Vive fuera de las tablas: borrar filas no lo toca.
create sequence public.card_number_seq start 100;
revoke all on sequence public.card_number_seq from public, anon, authenticated;
select setval('public.card_number_seq', greatest(100, (select max(number) from public.issued_cards),
    (select max(substr(code, 4, 6)::int) from public.cards where code ~ '^RC-[0-9]{6}-[A-Z0-9]{4}$' and code < 'RC-999000')));

-- Cuenta tambien las tarjetas asignadas que no se generaron en la app. Del 999000 en
-- adelante son de prueba.
create function public.app_use_card_number() returns trigger
language plpgsql security definer set search_path = public, extensions as $$
begin
    if new.code ~ '^RC-[0-9]{6}-[A-Z0-9]{4}$' and new.code < 'RC-999000'
       and substr(new.code, 4, 6)::int > (select last_value from card_number_seq) then
        perform setval('public.card_number_seq', substr(new.code, 4, 6)::int);
    end if;
    return new;
end $$;
revoke all on function public.app_use_card_number() from public, anon, authenticated;
create trigger issued_cards_number after insert or update of code on public.issued_cards for each row execute function public.app_use_card_number();
create trigger cards_number after insert or update of code on public.cards for each row execute function public.app_use_card_number();

-- Igual que en 010, pero el primer numero sale del contador.
create or replace function public.app_create_cards(p_token uuid, p_count int) returns jsonb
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
    select last_value + 1 into v_first from card_number_seq;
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

commit;
