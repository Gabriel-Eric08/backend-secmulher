-- ==============================================================================
-- Remove os dados de TESTE do módulo de recursos humanos (criados por rh-inserir.sql)
-- ==============================================================================
-- A categoria "Recursos Humanos" e as permissões são mantidas.
--
-- Rodar: psql -U <usuario> -d omnibase -f scripts/teste/rh-remover.sql

BEGIN;
DELETE FROM hr_interns WHERE cpf LIKE '9000000%';
COMMIT;
