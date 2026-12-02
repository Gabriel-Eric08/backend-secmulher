-- ==============================================================================
-- Remove os dados de TESTE do módulo de tarefas (criados por tarefas-inserir.sql)
-- ==============================================================================
-- Tarefas, subtarefas, pendências e histórico caem em cascata com as metas. A categoria "Tarefas"
-- e as permissões são mantidas.
--
-- Rodar: psql -U <usuario> -d omnibase -f scripts/teste/tarefas-remover.sql

BEGIN;
DELETE FROM task_goals WHERE id IN (
  'f4000000-0000-4000-8000-000000000001', 'f4000000-0000-4000-8000-000000000002',
  'f4000000-0000-4000-8000-000000000003', 'f4000000-0000-4000-8000-000000000004',
  'f4000000-0000-4000-8000-000000000005');
COMMIT;
