-- ==============================================================================
-- Remove os dados de TESTE do módulo de frotas (criados por frota-inserir.sql)
-- ==============================================================================
-- Participantes caem em cascata com as viagens; viagens saem antes dos motoristas e veículos
-- (RESTRICT). A categoria "Frota" e as permissões são mantidas.
--
-- Rodar: psql -U <usuario> -d omnibase -f scripts/teste/frota-remover.sql

BEGIN;
DELETE FROM fleet_trips
WHERE vehicle_id IN (SELECT id FROM fleet_vehicles WHERE plate LIKE 'DEM%')
   OR driver_id IN (SELECT id FROM fleet_drivers WHERE license_number LIKE '9000000000%');
DELETE FROM fleet_vehicles WHERE plate LIKE 'DEM%';
DELETE FROM fleet_drivers WHERE license_number LIKE '9000000000%';
COMMIT;
