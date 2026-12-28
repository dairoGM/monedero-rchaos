-- ============================================================================
-- Corrige el error "UPDATE requires a WHERE clause" al guardar la configuracion.
-- La API de Supabase carga la extension safeupdate, que rechaza todo UPDATE o DELETE
-- sin WHERE, tambien dentro de las funciones. Por conexion directa no se carga.
-- Se aplica despues de 007. Igual que en 006 salvo el WHERE. No cambia ningun dato.
-- ============================================================================
begin;

create or replace function public.app_save_settings(p_token uuid, p_opening_fee_bp int, p_opening_usd_cents bigint, p_rate_cents bigint default null) returns jsonb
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
           rate = coalesce(p_rate_cents / 100.0, rate), updated_by = me.id, updated_at = now() where id;
    return app_settings_json();
end $$;

commit;
