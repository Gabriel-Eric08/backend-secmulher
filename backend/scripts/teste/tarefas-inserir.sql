-- ==============================================================================
-- Dados de TESTE do módulo de tarefas
-- ==============================================================================
-- Cria (em uma transação):
--   - a categoria nativa "Tarefas" (table_reference = 'tasks'), se ainda não existir;
--   - leitura em "Tarefas" para as servidoras do profile "seed" e a técnica do financeiro (quem tem
--     leitura atualiza as tarefas sob sua responsabilidade);
--   - 5 metas (ids f4000000-0000-4000-8000-00000000000N), uma em cada situação: duas em andamento
--     (uma atrasada), uma pausada, uma concluída e uma cancelada;
--   - 16 tarefas e subtarefas cobrindo todos os status (a fazer, em andamento, aguardando, com
--     impedimento, pausada, concluída, cancelada), prazos perto do fim e vencidos, tarefa parada há
--     mais de 7 dias e responsável em texto livre;
--   - pendências abertas e resolvidas e o histórico de cada meta e tarefa.
-- As datas são relativas ao dia em que o script roda. Depende dos usuários do profile "seed" (e, se
-- existir, da técnica emendas.financeiro); sem eles, a autoria e os responsáveis ficam vazios.
--
-- Rodar:   psql -U <usuario> -d omnibase -f scripts/teste/tarefas-inserir.sql
-- Remover: psql -U <usuario> -d omnibase -f scripts/teste/tarefas-remover.sql
-- Recusa rodar se os dados de teste já existirem.

BEGIN;

-- Momento relativo a hoje no horário de Recife: dias a partir de hoje + hora do dia
CREATE FUNCTION pg_temp.at(p_days INT, p_hour INT) RETURNS TIMESTAMPTZ AS $$
  SELECT (date_trunc('day', now() AT TIME ZONE 'America/Recife') + make_interval(days => p_days, hours => p_hour))
         AT TIME ZONE 'America/Recife';
$$ LANGUAGE sql;

CREATE FUNCTION pg_temp.day(p_days INT) RETURNS DATE AS $$
  SELECT (now() AT TIME ZONE 'America/Recife')::date + p_days;
$$ LANGUAGE sql;

-- Mudança de status no formato do histórico: {"status": {"antigo": ..., "novo": ...}}
CREATE FUNCTION pg_temp.st(p_old TEXT, p_new TEXT) RETURNS JSONB AS $$
  SELECT jsonb_build_object('status', jsonb_build_object('antigo', p_old, 'novo', p_new));
$$ LANGUAGE sql;

CREATE FUNCTION pg_temp.act(p_goal UUID, p_task UUID, p_kind TEXT, p_description TEXT, p_changes JSONB,
                            p_pendency UUID, p_user UUID, p_at TIMESTAMPTZ) RETURNS VOID AS $$
  INSERT INTO task_activities (goal_id, task_id, kind, description, changes, pendency_id, user_id, occurred_at, created_at)
  VALUES (p_goal, p_task, p_kind, p_description, p_changes, p_pendency, p_user, p_at, p_at);
$$ LANGUAGE sql;

-- Tarefa (ou subtarefa, com p_parent) já com o registro de cadastro no histórico
CREATE FUNCTION pg_temp.task(p_goal UUID, p_parent UUID, p_title TEXT, p_description TEXT, p_priority TEXT,
                             p_start DATE, p_due DATE, p_user UUID, p_name TEXT, p_position INT,
                             p_by UUID, p_at TIMESTAMPTZ) RETURNS UUID AS $$
DECLARE
  t UUID;
BEGIN
  INSERT INTO tasks (goal_id, parent_id, title, description, priority, start_date, due_date, status,
                     responsible_user_id, responsible_name, position, last_activity_at, created_by, created_at, updated_at)
  VALUES (p_goal, p_parent, p_title, p_description, p_priority, p_start, p_due, 'TODO',
          p_user, COALESCE(p_name, (SELECT name FROM users WHERE id = p_user)), p_position, p_at, p_by, p_at, p_at)
  RETURNING id INTO t;
  PERFORM pg_temp.act(p_goal, t, 'CREATED',
    CASE WHEN p_parent IS NULL THEN 'Tarefa cadastrada'
         ELSE 'Subtarefa cadastrada em "' || (SELECT title FROM tasks WHERE id = p_parent) || '"' END,
    NULL, NULL, p_by, p_at);
  RETURN t;
END;
$$ LANGUAGE plpgsql;

-- Início (TODO -> IN_PROGRESS)
CREATE FUNCTION pg_temp.start(p_task UUID, p_by UUID, p_at TIMESTAMPTZ) RETURNS VOID AS $$
  UPDATE tasks SET status = 'IN_PROGRESS', started_at = p_at WHERE id = p_task;
  SELECT pg_temp.act(goal_id, id, 'STARTED', NULL, pg_temp.st('TODO', 'IN_PROGRESS'), NULL, p_by, p_at)
  FROM tasks WHERE id = p_task;
$$ LANGUAGE sql;

-- Conclusão a partir de IN_PROGRESS
CREATE FUNCTION pg_temp.complete(p_task UUID, p_description TEXT, p_by UUID, p_at TIMESTAMPTZ) RETURNS VOID AS $$
  UPDATE tasks SET status = 'COMPLETED', completed_at = p_at, completed_by = p_by WHERE id = p_task;
  SELECT pg_temp.act(goal_id, id, 'COMPLETED', p_description, pg_temp.st('IN_PROGRESS', 'COMPLETED'), NULL, p_by, p_at)
  FROM tasks WHERE id = p_task;
$$ LANGUAGE sql;

-- Pendência aberta; p_status_before/after = mudança de status que ela provoca
CREATE FUNCTION pg_temp.pendency(p_task UUID, p_kind TEXT, p_description TEXT, p_waiting_on TEXT,
                                 p_status_before TEXT, p_status_after TEXT, p_by UUID, p_at TIMESTAMPTZ) RETURNS UUID AS $$
DECLARE
  p UUID;
BEGIN
  INSERT INTO task_pendencies (task_id, kind, description, waiting_on, opened_at, opened_by)
  VALUES (p_task, p_kind, p_description, p_waiting_on, p_at, p_by) RETURNING id INTO p;
  UPDATE tasks SET status = p_status_after WHERE id = p_task;
  PERFORM pg_temp.act(goal_id, id, 'PENDENCY_OPENED',
    CASE p_kind WHEN 'WAITING' THEN 'Aguardando' ELSE 'Impedimento' END || ': ' || p_description
      || COALESCE(' (' || p_waiting_on || ')', ''),
    pg_temp.st(p_status_before, p_status_after), p, p_by, p_at)
  FROM tasks WHERE id = p_task;
  RETURN p;
END;
$$ LANGUAGE plpgsql;

CREATE FUNCTION pg_temp.resolve(p_pendency UUID, p_resolution TEXT, p_status_before TEXT, p_status_after TEXT,
                                p_by UUID, p_at TIMESTAMPTZ) RETURNS VOID AS $$
  UPDATE task_pendencies SET resolved_at = p_at, resolved_by = p_by, resolution = p_resolution WHERE id = p_pendency;
  UPDATE tasks SET status = p_status_after WHERE id = (SELECT task_id FROM task_pendencies WHERE id = p_pendency);
  SELECT pg_temp.act(t.goal_id, t.id, 'PENDENCY_RESOLVED',
    'Pendência resolvida (' || CASE p.kind WHEN 'WAITING' THEN 'aguardando' ELSE 'impedimento' END || '): ' || p_resolution,
    pg_temp.st(p_status_before, p_status_after), p.id, p_by, p_at)
  FROM task_pendencies p JOIN tasks t ON t.id = p.task_id WHERE p.id = p_pendency;
$$ LANGUAGE sql;

DO $$
DECLARE
  u_admin UUID := (SELECT id FROM users WHERE name = 'Administrador' ORDER BY created_at LIMIT 1);
  u_coord UUID := (SELECT id FROM users WHERE email = 'coordenacao@secmulher.demo');
  u_psi UUID := (SELECT id FROM users WHERE email = 'psicologia@secmulher.demo');
  u_social UUID := (SELECT id FROM users WHERE email = 'assistencia@secmulher.demo');
  u_recep UUID := (SELECT id FROM users WHERE email = 'recepcao@secmulher.demo');
  u_cursos UUID := (SELECT id FROM users WHERE email = 'cursos@secmulher.demo');
  u_fin UUID := (SELECT id FROM users WHERE email = 'emendas.financeiro@secmulher.demo');
  cat UUID;
  g1 UUID := 'f4000000-0000-4000-8000-000000000001';
  g2 UUID := 'f4000000-0000-4000-8000-000000000002';
  g3 UUID := 'f4000000-0000-4000-8000-000000000003';
  g4 UUID := 'f4000000-0000-4000-8000-000000000004';
  g5 UUID := 'f4000000-0000-4000-8000-000000000005';
  t UUID; t_parent UUID; p UUID;
BEGIN
  IF EXISTS (SELECT 1 FROM task_goals WHERE id IN (g1, g2, g3, g4, g5)) THEN
    RAISE EXCEPTION 'Dados de teste de tarefas já existem; rode scripts/teste/tarefas-remover.sql antes';
  END IF;
  u_admin := COALESCE(u_admin, u_coord);
  u_coord := COALESCE(u_coord, u_admin);

  -- Categoria de acesso do módulo
  SELECT id INTO cat FROM categories WHERE table_reference = 'tasks' ORDER BY created_at LIMIT 1;
  IF cat IS NULL THEN
    INSERT INTO categories (name, entity_type, table_reference) VALUES ('Tarefas', 'native', 'tasks') RETURNING id INTO cat;
  END IF;
  INSERT INTO permissions (user_id, category_id, can_read, can_create, can_update, can_delete)
  SELECT u, cat, TRUE, FALSE, FALSE, FALSE
  FROM unnest(ARRAY[u_psi, u_social, u_recep, u_cursos, u_fin]) AS u
  WHERE u IS NOT NULL AND u <> u_coord
  ON CONFLICT (user_id, category_id) DO NOTHING;

  -- ================================================================ 1) Em andamento, prazo em 12 dias
  INSERT INTO task_goals (id, title, description, owner_user_id, start_date, due_date, status, created_by, created_at)
  VALUES (g1, 'Campanha 16 Dias de Ativismo', 'Programação de eventos, material gráfico e divulgação da campanha anual',
    u_coord, pg_temp.day(-30), pg_temp.day(12), 'ACTIVE', u_coord, pg_temp.at(-30, 9));
  PERFORM pg_temp.act(g1, NULL, 'CREATED', 'Meta cadastrada', NULL, NULL, u_coord, pg_temp.at(-30, 9));

  t := pg_temp.task(g1, NULL, 'Definir programação dos eventos', 'Datas, locais e convidadas de cada evento', 'HIGH',
    pg_temp.day(-30), pg_temp.day(-18), u_coord, NULL, 0, u_coord, pg_temp.at(-30, 10));
  PERFORM pg_temp.start(t, u_coord, pg_temp.at(-29, 9));
  PERFORM pg_temp.complete(t, 'Programação aprovada em reunião de equipe', u_coord, pg_temp.at(-16, 15));

  t_parent := pg_temp.task(g1, NULL, 'Produzir material gráfico', 'Cartazes, folders e banners da campanha', 'HIGH',
    pg_temp.day(-14), pg_temp.day(2), NULL, 'Agência Comunica Mais', 1, u_coord, pg_temp.at(-28, 10));
  PERFORM pg_temp.start(t_parent, u_coord, pg_temp.at(-10, 9));
  t := pg_temp.task(g1, t_parent, 'Cartazes A3', NULL, 'MEDIUM', pg_temp.day(-10), pg_temp.day(-3),
    NULL, 'Agência Comunica Mais', 0, u_coord, pg_temp.at(-10, 9));
  PERFORM pg_temp.start(t, u_coord, pg_temp.at(-10, 10));
  PERFORM pg_temp.complete(t, '500 cartazes entregues no almoxarifado', u_coord, pg_temp.at(-3, 16));
  t := pg_temp.task(g1, t_parent, 'Folders e panfletos', NULL, 'HIGH', pg_temp.day(-10), pg_temp.day(2),
    NULL, 'Agência Comunica Mais', 1, u_coord, pg_temp.at(-10, 9));
  PERFORM pg_temp.start(t, u_coord, pg_temp.at(-4, 10));

  t := pg_temp.task(g1, NULL, 'Reservar auditório para o ato de encerramento', NULL, 'MEDIUM',
    pg_temp.day(-20), pg_temp.day(5), u_recep, NULL, 2, u_coord, pg_temp.at(-20, 11));
  PERFORM pg_temp.start(t, u_recep, pg_temp.at(-8, 10));
  PERFORM pg_temp.pendency(t, 'WAITING', 'Confirmação da reserva do auditório', 'Prefeitura do Recife',
    'IN_PROGRESS', 'WAITING', u_recep, pg_temp.at(-4, 14));

  t := pg_temp.task(g1, NULL, 'Divulgação nas redes sociais', 'Calendário de posts e artes para os 16 dias', 'MEDIUM',
    NULL, pg_temp.day(8), u_cursos, NULL, 3, u_coord, pg_temp.at(-20, 11));
  t := pg_temp.task(g1, NULL, 'Contratar intérprete de Libras', 'Para o ato de encerramento', 'HIGH',
    NULL, pg_temp.day(1), u_coord, NULL, 4, u_coord, pg_temp.at(-6, 9));

  PERFORM pg_temp.act(g1, NULL, 'NOTE', 'Reunião de alinhamento com a agência; prazo dos folders mantido.',
    NULL, NULL, u_coord, pg_temp.at(-1, 16));

  -- ================================================================ 2) Em andamento, atrasada, com impedimento parado
  INSERT INTO task_goals (id, title, description, owner_user_id, start_date, due_date, status, created_by, created_at)
  VALUES (g2, 'Implantar triagem padronizada', 'Formulário único de triagem e treinamento da equipe de acolhimento',
    u_psi, pg_temp.day(-60), pg_temp.day(-5), 'ACTIVE', u_coord, pg_temp.at(-60, 9));
  PERFORM pg_temp.act(g2, NULL, 'CREATED', 'Meta cadastrada', NULL, NULL, u_coord, pg_temp.at(-60, 9));

  t := pg_temp.task(g2, NULL, 'Revisar formulário de triagem', 'Incluir perguntas de avaliação de risco', 'HIGH',
    pg_temp.day(-58), pg_temp.day(-40), u_psi, NULL, 0, u_psi, pg_temp.at(-60, 10));
  PERFORM pg_temp.start(t, u_psi, pg_temp.at(-58, 9));
  p := pg_temp.pendency(t, 'WAITING', 'Parecer sobre os campos sigilosos', 'Jurídico',
    'IN_PROGRESS', 'WAITING', u_psi, pg_temp.at(-50, 10));
  PERFORM pg_temp.resolve(p, 'Parecer favorável, com ajuste no termo de consentimento', 'WAITING', 'IN_PROGRESS',
    u_psi, pg_temp.at(-45, 15));
  PERFORM pg_temp.complete(t, NULL, u_psi, pg_temp.at(-40, 17));

  t := pg_temp.task(g2, NULL, 'Treinar equipe da recepção', 'Duas turmas de 4 horas', 'URGENT',
    pg_temp.day(-30), pg_temp.day(-5), u_psi, NULL, 1, u_psi, pg_temp.at(-45, 10));
  PERFORM pg_temp.start(t, u_psi, pg_temp.at(-25, 9));
  PERFORM pg_temp.pendency(t, 'IMPEDIMENT', 'Sala de treinamento interditada para reforma', 'Manutenção predial',
    'IN_PROGRESS', 'BLOCKED', u_psi, pg_temp.at(-12, 10));

  t := pg_temp.task(g2, NULL, 'Validar fluxo com a coordenação', NULL, 'MEDIUM',
    NULL, pg_temp.day(-2), u_coord, NULL, 2, u_psi, pg_temp.at(-45, 10));

  -- ================================================================ 3) Pausada
  INSERT INTO task_goals (id, title, description, owner_user_id, start_date, due_date, status, hold_reason, on_hold_since,
    created_by, created_at)
  VALUES (g3, 'Renovação da frota', 'Substituir o Gol baixado por uma van acessível', u_coord, pg_temp.day(-50), pg_temp.day(90),
    'ON_HOLD', 'Aguardando aprovação do orçamento 2027', pg_temp.at(-20, 11), u_coord, pg_temp.at(-50, 9));
  PERFORM pg_temp.act(g3, NULL, 'CREATED', 'Meta cadastrada', NULL, NULL, u_coord, pg_temp.at(-50, 9));

  t := pg_temp.task(g3, NULL, 'Levantar cotações de vans', 'Mínimo de três fornecedores', 'HIGH',
    pg_temp.day(-48), pg_temp.day(-25), u_fin, NULL, 0, u_coord, pg_temp.at(-50, 10));
  PERFORM pg_temp.start(t, COALESCE(u_fin, u_coord), pg_temp.at(-48, 9));
  PERFORM pg_temp.complete(t, 'Três cotações anexadas ao processo', COALESCE(u_fin, u_coord), pg_temp.at(-25, 16));

  t := pg_temp.task(g3, NULL, 'Abrir processo de compra no SEI', NULL, 'HIGH',
    pg_temp.day(-24), pg_temp.day(30), u_fin, NULL, 1, u_coord, pg_temp.at(-50, 10));
  PERFORM pg_temp.start(t, COALESCE(u_fin, u_coord), pg_temp.at(-24, 9));
  UPDATE tasks SET status = 'ON_HOLD', hold_reason = 'Aguardando aprovação do orçamento 2027', on_hold_since = pg_temp.at(-20, 11)
  WHERE id = t;
  PERFORM pg_temp.act(g3, t, 'PUT_ON_HOLD', 'Aguardando aprovação do orçamento 2027', pg_temp.st('IN_PROGRESS', 'ON_HOLD'),
    NULL, u_coord, pg_temp.at(-20, 11));

  t := pg_temp.task(g3, NULL, 'Definir destinação do Gol baixado', 'Leilão ou doação', 'LOW',
    NULL, NULL, u_recep, NULL, 2, u_coord, pg_temp.at(-50, 10));

  PERFORM pg_temp.act(g3, NULL, 'PUT_ON_HOLD', 'Aguardando aprovação do orçamento 2027', pg_temp.st('ACTIVE', 'ON_HOLD'),
    NULL, u_coord, pg_temp.at(-20, 11));

  -- ================================================================ 4) Concluída
  INSERT INTO task_goals (id, title, description, owner_user_id, start_date, due_date, status, completed_at, completed_by,
    created_by, created_at)
  VALUES (g4, 'Relatório anual de atividades 2025', 'Consolidação e publicação do relatório no portal', u_coord,
    pg_temp.day(-120), pg_temp.day(-45), 'COMPLETED', pg_temp.at(-46, 17), u_coord, u_coord, pg_temp.at(-120, 9));
  PERFORM pg_temp.act(g4, NULL, 'CREATED', 'Meta cadastrada', NULL, NULL, u_coord, pg_temp.at(-120, 9));

  t := pg_temp.task(g4, NULL, 'Consolidar números de atendimentos', NULL, 'HIGH',
    pg_temp.day(-118), pg_temp.day(-90), u_social, NULL, 0, u_coord, pg_temp.at(-120, 10));
  PERFORM pg_temp.start(t, COALESCE(u_social, u_coord), pg_temp.at(-118, 9));
  PERFORM pg_temp.complete(t, NULL, COALESCE(u_social, u_coord), pg_temp.at(-92, 16));

  t := pg_temp.task(g4, NULL, 'Redigir e diagramar o relatório', NULL, 'MEDIUM',
    pg_temp.day(-90), pg_temp.day(-50), u_coord, NULL, 1, u_coord, pg_temp.at(-120, 10));
  PERFORM pg_temp.start(t, u_coord, pg_temp.at(-88, 9));
  PERFORM pg_temp.complete(t, 'Versão final aprovada pela secretária', u_coord, pg_temp.at(-47, 18));

  t := pg_temp.task(g4, NULL, 'Versão em inglês do relatório', NULL, 'LOW',
    NULL, pg_temp.day(-45), NULL, 'Tradutora voluntária', 2, u_coord, pg_temp.at(-120, 10));
  UPDATE tasks SET status = 'CANCELLED', cancelled_at = pg_temp.at(-60, 10), cancelled_by = u_coord WHERE id = t;
  PERFORM pg_temp.act(g4, t, 'CANCELLED', 'Fora do escopo deste ano', pg_temp.st('TODO', 'CANCELLED'),
    NULL, u_coord, pg_temp.at(-60, 10));

  PERFORM pg_temp.act(g4, NULL, 'COMPLETED', 'Relatório publicado no portal da secretaria', pg_temp.st('ACTIVE', 'COMPLETED'),
    NULL, u_coord, pg_temp.at(-46, 17));

  -- ================================================================ 5) Cancelada (tarefa em aberto cancelada junto)
  INSERT INTO task_goals (id, title, description, owner_user_id, start_date, due_date, status, cancelled_at, cancelled_by,
    created_by, created_at)
  VALUES (g5, 'Parceria com universidades para estágio', 'Estágio supervisionado de psicologia e serviço social', u_coord,
    pg_temp.day(-90), pg_temp.day(-10), 'CANCELLED', pg_temp.at(-35, 10), u_coord, u_coord, pg_temp.at(-90, 9));
  PERFORM pg_temp.act(g5, NULL, 'CREATED', 'Meta cadastrada', NULL, NULL, u_coord, pg_temp.at(-90, 9));

  t := pg_temp.task(g5, NULL, 'Mapear cursos de psicologia e serviço social', NULL, 'MEDIUM',
    pg_temp.day(-88), pg_temp.day(-70), u_social, NULL, 0, u_coord, pg_temp.at(-90, 10));
  PERFORM pg_temp.start(t, COALESCE(u_social, u_coord), pg_temp.at(-88, 9));
  PERFORM pg_temp.complete(t, 'Seis cursos mapeados na Região Metropolitana', COALESCE(u_social, u_coord), pg_temp.at(-70, 15));

  t := pg_temp.task(g5, NULL, 'Minuta do termo de cooperação', NULL, 'HIGH',
    pg_temp.day(-70), pg_temp.day(-20), u_coord, NULL, 1, u_coord, pg_temp.at(-90, 10));
  PERFORM pg_temp.start(t, u_coord, pg_temp.at(-60, 9));
  UPDATE tasks SET status = 'CANCELLED', cancelled_at = pg_temp.at(-35, 10), cancelled_by = u_coord WHERE id = t;
  PERFORM pg_temp.act(g5, t, 'CANCELLED', 'Cancelada junto com a meta: universidade suspendeu o programa de estágios',
    pg_temp.st('IN_PROGRESS', 'CANCELLED'), NULL, u_coord, pg_temp.at(-35, 10));

  PERFORM pg_temp.act(g5, NULL, 'CANCELLED', 'Universidade suspendeu o programa de estágios',
    pg_temp.st('ACTIVE', 'CANCELLED'), NULL, u_coord, pg_temp.at(-35, 10));

  -- ================================================================ última atividade
  UPDATE tasks x SET last_activity_at = a.last, updated_at = a.last
  FROM (SELECT task_id, MAX(occurred_at) AS last FROM task_activities
        WHERE goal_id IN (g1, g2, g3, g4, g5) AND task_id IS NOT NULL GROUP BY task_id) a
  WHERE x.id = a.task_id;
  -- A meta registra a atividade dela e das suas tarefas
  UPDATE task_goals x SET last_activity_at = a.last, updated_at = a.last
  FROM (SELECT goal_id, MAX(occurred_at) AS last FROM task_activities
        WHERE goal_id IN (g1, g2, g3, g4, g5) GROUP BY goal_id) a
  WHERE x.id = a.goal_id;
END $$;

COMMIT;
