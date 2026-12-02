-- ==============================================================================
-- Remove os dados de TESTE do módulo financeiro (criados por financeiro-inserir.sql)
-- ==============================================================================
-- Lançamentos e operações são imutáveis e referenciados com RESTRICT, então saem antes das ações,
-- subações e empenhos. A categoria "Financeiro" e a permissão da técnica são mantidas.
--
-- Rodar: psql -U <usuario> -d omnibase -f scripts/teste/financeiro-remover.sql

BEGIN;
CREATE TEMP TABLE demo_fin_ops ON COMMIT DROP AS
  SELECT DISTINCT e.operation_id AS id FROM finance_entries e
  JOIN finance_actions a ON a.id = e.action_id WHERE a.code LIKE 'DEMO-%';
DELETE FROM finance_entries WHERE operation_id IN (SELECT id FROM demo_fin_ops);
DELETE FROM finance_operations WHERE id IN (SELECT id FROM demo_fin_ops);
DELETE FROM finance_commitments WHERE action_id IN (SELECT id FROM finance_actions WHERE code LIKE 'DEMO-%');
DELETE FROM finance_actions WHERE code LIKE 'DEMO-%';
COMMIT;
