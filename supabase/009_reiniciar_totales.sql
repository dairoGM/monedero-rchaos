-- ============================================================================
-- 1.7.0: el master puede poner a cero los totales de hoy en todos los telefonos.
-- Solo se guarda la hora del reinicio: la app suma lo posterior a ella. No borra
-- movimientos ni cambia saldos. Se aplica despues de 008.
-- ============================================================================
begin;

-- Nula hasta el primer reinicio.
alter table public.app_settings add column totals_from timestamptz;

create or replace function public.app_settings_json() returns jsonb
language sql stable security definer set search_path = public, extensions as $$
    select jsonb_build_object('opening_fee_bp', (opening_fee_pct * 100)::int, 'opening_usd_cents', (opening_usd * 100)::bigint,
                              'rate_cents', (rate * 100)::bigint, 'totals_from', app_ms(totals_from)) from app_settings
$$;

create function public.app_reset_totals(p_token uuid) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
begin
    perform app_require_master(p_token);
    update app_settings set totals_from = now() where id;
    return app_settings_json();
end $$;
revoke all on function public.app_reset_totals(uuid) from public, anon, authenticated;
grant execute on function public.app_reset_totals(uuid) to anon, authenticated;

commit;
