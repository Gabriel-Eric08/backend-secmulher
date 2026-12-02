-- ==============================================================================
-- Dados de TESTE do módulo financeiro
-- ==============================================================================
-- Cria (em uma transação):
--   - a categoria nativa "Financeiro" (table_reference = 'finance_actions'), se ainda não existir;
--   - leitura, criação e edição em "Financeiro" para a técnica emendas.financeiro@secmulher.demo
--     (se ela existir, ou seja, se emendas-inserir.sql já rodou);
--   - 4 ações (códigos DEMO-4321 a DEMO-4323 e DEMO-4399, esta desativada) com 7 subações;
--   - o histórico de operações de 2026 em ordem cronológica: valor inicial, distribuição, TAC (Método C),
--     transferência entre subações (Método A) e entre ações (Método B);
--   - 6 empenhos (2026NE900101 a 2026NE900106) com liquidações, pagamentos e uma anulação parcial,
--     cobrindo empenho pago, parcialmente liquidado, parcialmente pago e só empenhado.
-- Os saldos gravados nas ações e subações são recalculados no fim a partir dos lançamentos, como o
-- sistema faz. Depende dos usuários do profile "seed" para autoria; sem eles, a autoria fica vazia.
--
-- Rodar:   psql -U <usuario> -d omnibase -f scripts/teste/financeiro-inserir.sql
-- Remover: psql -U <usuario> -d omnibase -f scripts/teste/financeiro-remover.sql
-- Recusa rodar se os dados de teste já existirem.

BEGIN;

-- Operação (cabeçalho) com a data real; occurred_at = data da operação às 10h (horário de Recife)
CREATE FUNCTION pg_temp.fin_op(p_method TEXT, p_amount NUMERIC, p_description TEXT, p_user UUID,
                               p_commitment UUID, p_date DATE) RETURNS UUID AS $$
  INSERT INTO finance_operations (method, amount, description, performed_by, commitment_id, operation_date, occurred_at)
  VALUES (p_method, p_amount, p_description, p_user, p_commitment, p_date,
          (p_date + time '10:00') AT TIME ZONE 'America/Recife')
  RETURNING id;
$$ LANGUAGE sql;

-- Lançamento com sinal. p_sub nulo = valor total da ação (só BUDGET)
CREATE FUNCTION pg_temp.fin_entry(p_op UUID, p_action UUID, p_sub UUID, p_kind TEXT, p_amount NUMERIC)
RETURNS VOID AS $$
  INSERT INTO finance_entries (operation_id, action_id, sub_action_id, kind, amount)
  VALUES (p_op, p_action, p_sub, p_kind, p_amount);
$$ LANGUAGE sql;

DO $$
DECLARE
  u_admin UUID := (SELECT id FROM users WHERE name = 'Administrador' ORDER BY created_at LIMIT 1);
  u_coord UUID := (SELECT id FROM users WHERE email = 'coordenacao@secmulher.demo');
  u_fin UUID := (SELECT id FROM users WHERE email = 'emendas.financeiro@secmulher.demo');
  cat UUID;
  a1 UUID; a2 UUID; a3 UUID; a4 UUID;
  s11 UUID; s12 UUID; s13 UUID; s21 UUID; s22 UUID; s31 UUID; s32 UUID;
  ne1 UUID; ne2 UUID; ne3 UUID; ne4 UUID; ne5 UUID; ne6 UUID;
  op UUID;
BEGIN
  IF EXISTS (SELECT 1 FROM finance_actions WHERE code LIKE 'DEMO-%')
     OR EXISTS (SELECT 1 FROM finance_commitments WHERE number LIKE '2026NE9001%') THEN
    RAISE EXCEPTION 'Dados de teste do financeiro já existem; rode scripts/teste/financeiro-remover.sql antes';
  END IF;
  u_admin := COALESCE(u_admin, u_coord);
  u_coord := COALESCE(u_coord, u_admin);
  u_fin := COALESCE(u_fin, u_coord);

  -- Categoria de acesso do módulo
  SELECT id INTO cat FROM categories WHERE table_reference = 'finance_actions' ORDER BY created_at LIMIT 1;
  IF cat IS NULL THEN
    INSERT INTO categories (name, entity_type, table_reference) VALUES ('Financeiro', 'native', 'finance_actions') RETURNING id INTO cat;
  END IF;
  IF u_fin <> u_coord THEN
    INSERT INTO permissions (user_id, category_id, can_read, can_create, can_update, can_delete)
    VALUES (u_fin, cat, TRUE, TRUE, TRUE, FALSE)
    ON CONFLICT (user_id, category_id) DO NOTHING;
  END IF;

  -- Ações e subações (saldos zerados; recalculados no fim a partir dos lançamentos)
  INSERT INTO finance_actions (code, name, description, created_by, created_at)
    VALUES ('DEMO-4321', 'Enfrentamento à violência contra a mulher', 'Rede de acolhimento, centros de referência e campanhas', u_coord, TIMESTAMPTZ '2026-01-15 09:00-03') RETURNING id INTO a1;
  INSERT INTO finance_actions (code, name, description, created_by, created_at)
    VALUES ('DEMO-4322', 'Autonomia econômica das mulheres', 'Qualificação profissional e economia solidária', u_coord, TIMESTAMPTZ '2026-01-15 09:30-03') RETURNING id INTO a2;
  INSERT INTO finance_actions (code, name, description, created_by, created_at)
    VALUES ('DEMO-4323', 'Gestão e manutenção da secretaria', 'Custeio administrativo', u_coord, TIMESTAMPTZ '2026-01-20 09:00-03') RETURNING id INTO a3;
  INSERT INTO finance_actions (code, name, description, is_active, created_by, created_at)
    VALUES ('DEMO-4399', 'Programa Mulher Conectada (encerrado)', 'Ação desativada: programa encerrado em 2026', FALSE, u_coord, TIMESTAMPTZ '2026-01-25 09:00-03') RETURNING id INTO a4;

  INSERT INTO finance_sub_actions (action_id, code, name, created_by, created_at) VALUES (a1, 'DEMO-4321.01', 'Casa Abrigo', u_coord, TIMESTAMPTZ '2026-01-30 09:00-03') RETURNING id INTO s11;
  INSERT INTO finance_sub_actions (action_id, code, name, created_by, created_at) VALUES (a1, 'DEMO-4321.02', 'Centros de Referência da Mulher', u_coord, TIMESTAMPTZ '2026-01-30 09:00-03') RETURNING id INTO s12;
  INSERT INTO finance_sub_actions (action_id, code, name, created_by, created_at) VALUES (a1, 'DEMO-4321.03', 'Campanhas educativas', u_coord, TIMESTAMPTZ '2026-01-30 09:00-03') RETURNING id INTO s13;
  INSERT INTO finance_sub_actions (action_id, code, name, created_by, created_at) VALUES (a2, 'DEMO-4322.01', 'Cursos profissionalizantes', u_coord, TIMESTAMPTZ '2026-01-30 09:00-03') RETURNING id INTO s21;
  INSERT INTO finance_sub_actions (action_id, code, name, created_by, created_at) VALUES (a2, 'DEMO-4322.02', 'Feiras e economia solidária', u_coord, TIMESTAMPTZ '2026-01-30 09:00-03') RETURNING id INTO s22;
  INSERT INTO finance_sub_actions (action_id, code, name, created_by, created_at) VALUES (a3, 'DEMO-4323.01', 'Manutenção de veículos', u_coord, TIMESTAMPTZ '2026-02-02 09:00-03') RETURNING id INTO s31;
  INSERT INTO finance_sub_actions (action_id, code, name, created_by, created_at) VALUES (a3, 'DEMO-4323.02', 'Material de expediente', u_coord, TIMESTAMPTZ '2026-02-02 09:00-03') RETURNING id INTO s32;

  -- Empenhos (valores executados preenchidos no fim, conforme as operações abaixo)
  INSERT INTO finance_commitments (number, commitment_date, sub_action_id, action_id, creditor, description, amount, created_by, created_at)
    VALUES ('2026NE900101', DATE '2026-03-10', s11, a1, 'Associação Lar Seguro', 'Manutenção da Casa Abrigo - 1º semestre', 300000.00, u_fin, TIMESTAMPTZ '2026-03-10 10:00-03') RETURNING id INTO ne1;
  INSERT INTO finance_commitments (number, commitment_date, sub_action_id, action_id, creditor, description, amount, created_by, created_at)
    VALUES ('2026NE900104', DATE '2026-03-20', s21, a2, 'Escola Técnica Profissionaliza', 'Turmas de cozinha, costura e informática', 250000.00, u_fin, TIMESTAMPTZ '2026-03-20 10:00-03') RETURNING id INTO ne4;
  INSERT INTO finance_commitments (number, commitment_date, sub_action_id, action_id, creditor, description, amount, created_by, created_at)
    VALUES ('2026NE900102', DATE '2026-04-02', s12, a1, 'Instituto Rede Mulher', 'Equipe técnica dos centros de referência', 180000.00, u_fin, TIMESTAMPTZ '2026-04-02 10:00-03') RETURNING id INTO ne2;
  INSERT INTO finance_commitments (number, commitment_date, sub_action_id, action_id, creditor, description, amount, created_by, created_at)
    VALUES ('2026NE900105', DATE '2026-04-10', s31, a3, 'Auto Peças e Serviços Capibaribe Ltda', 'Revisão e troca de pneus da frota', 45000.00, u_fin, TIMESTAMPTZ '2026-04-10 10:00-03') RETURNING id INTO ne5;
  INSERT INTO finance_commitments (number, commitment_date, sub_action_id, action_id, creditor, description, amount, created_by, created_at)
    VALUES ('2026NE900103', DATE '2026-07-01', s13, a1, 'Agência Comunica Mais Ltda', 'Campanha 16 Dias de Ativismo', 120000.00, u_fin, TIMESTAMPTZ '2026-07-01 10:00-03') RETURNING id INTO ne3;
  INSERT INTO finance_commitments (number, commitment_date, sub_action_id, action_id, creditor, description, amount, created_by, created_at)
    VALUES ('2026NE900106', DATE '2026-11-20', s32, a3, 'Papelaria Central Ltda', 'Material de expediente - 2º semestre', 18000.00, u_fin, TIMESTAMPTZ '2026-11-20 10:00-03') RETURNING id INTO ne6;

  -- ---------------------------------------------------------------- operações, em ordem cronológica

  -- Valores iniciais (entram todos como saldo a distribuir)
  op := pg_temp.fin_op('OPENING', 1200000.00, 'Valor inicial da ação DEMO-4321', u_coord, NULL, DATE '2026-01-15');
  PERFORM pg_temp.fin_entry(op, a1, NULL, 'BUDGET', 1200000.00);
  op := pg_temp.fin_op('OPENING', 800000.00, 'Valor inicial da ação DEMO-4322', u_coord, NULL, DATE '2026-01-15');
  PERFORM pg_temp.fin_entry(op, a2, NULL, 'BUDGET', 800000.00);
  op := pg_temp.fin_op('OPENING', 300000.00, 'Valor inicial da ação DEMO-4323', u_coord, NULL, DATE '2026-01-20');
  PERFORM pg_temp.fin_entry(op, a3, NULL, 'BUDGET', 300000.00);
  op := pg_temp.fin_op('OPENING', 50000.00, 'Valor inicial da ação DEMO-4399', u_coord, NULL, DATE '2026-01-25');
  PERFORM pg_temp.fin_entry(op, a4, NULL, 'BUDGET', 50000.00);

  -- Distribuição do saldo para as subações
  op := pg_temp.fin_op('DISTRIBUTION', 1100000.00, 'Distribuição inicial da LOA 2026', u_coord, NULL, DATE '2026-02-01');
  PERFORM pg_temp.fin_entry(op, a1, s11, 'BUDGET', 500000.00);
  PERFORM pg_temp.fin_entry(op, a1, s12, 'BUDGET', 400000.00);
  PERFORM pg_temp.fin_entry(op, a1, s13, 'BUDGET', 200000.00);
  op := pg_temp.fin_op('DISTRIBUTION', 700000.00, 'Distribuição inicial da LOA 2026', u_coord, NULL, DATE '2026-02-01');
  PERFORM pg_temp.fin_entry(op, a2, s21, 'BUDGET', 450000.00);
  PERFORM pg_temp.fin_entry(op, a2, s22, 'BUDGET', 250000.00);
  op := pg_temp.fin_op('DISTRIBUTION', 180000.00, 'Distribuição inicial da LOA 2026', u_coord, NULL, DATE '2026-02-03');
  PERFORM pg_temp.fin_entry(op, a3, s31, 'BUDGET', 120000.00);
  PERFORM pg_temp.fin_entry(op, a3, s32, 'BUDGET', 60000.00);

  -- Empenhos do 1º semestre
  op := pg_temp.fin_op('COMMITMENT', 300000.00, 'Empenho 2026NE900101 - Associação Lar Seguro', u_fin, ne1, DATE '2026-03-10');
  PERFORM pg_temp.fin_entry(op, a1, s11, 'COMMITTED', 300000.00);
  op := pg_temp.fin_op('COMMITMENT', 250000.00, 'Empenho 2026NE900104 - Escola Técnica Profissionaliza', u_fin, ne4, DATE '2026-03-20');
  PERFORM pg_temp.fin_entry(op, a2, s21, 'COMMITTED', 250000.00);
  op := pg_temp.fin_op('COMMITMENT', 180000.00, 'Empenho 2026NE900102 - Instituto Rede Mulher', u_fin, ne2, DATE '2026-04-02');
  PERFORM pg_temp.fin_entry(op, a1, s12, 'COMMITTED', 180000.00);
  op := pg_temp.fin_op('COMMITMENT', 45000.00, 'Empenho 2026NE900105 - Auto Peças e Serviços Capibaribe Ltda', u_fin, ne5, DATE '2026-04-10');
  PERFORM pg_temp.fin_entry(op, a3, s31, 'COMMITTED', 45000.00);

  op := pg_temp.fin_op('LIQUIDATION', 100000.00, 'Liquidação da 1ª parcela (jan-mar)', u_fin, ne1, DATE '2026-05-10');
  PERFORM pg_temp.fin_entry(op, a1, s11, 'LIQUIDATED', 100000.00);
  op := pg_temp.fin_op('PAYMENT', 100000.00, 'Pagamento da 1ª parcela', u_fin, ne1, DATE '2026-05-20');
  PERFORM pg_temp.fin_entry(op, a1, s11, 'PAID', 100000.00);

  -- TAC (Método C): 150 mil na ação, 100 mil direto para Campanhas, 50 mil ficam a distribuir
  op := pg_temp.fin_op('TAC', 150000.00, 'TAC 03/2026 - reforço para campanhas educativas', u_coord, NULL, DATE '2026-06-10');
  PERFORM pg_temp.fin_entry(op, a1, NULL, 'BUDGET', 150000.00);
  PERFORM pg_temp.fin_entry(op, a1, s13, 'BUDGET', 100000.00);
  op := pg_temp.fin_op('LIQUIDATION', 30000.00, 'Liquidação da nota fiscal 4512', u_fin, ne5, DATE '2026-06-10');
  PERFORM pg_temp.fin_entry(op, a3, s31, 'LIQUIDATED', 30000.00);
  op := pg_temp.fin_op('LIQUIDATION', 180000.00, 'Liquidação integral do empenho 2026NE900102', u_fin, ne2, DATE '2026-06-15');
  PERFORM pg_temp.fin_entry(op, a1, s12, 'LIQUIDATED', 180000.00);
  op := pg_temp.fin_op('PAYMENT', 30000.00, 'Pagamento da nota fiscal 4512', u_fin, ne5, DATE '2026-06-20');
  PERFORM pg_temp.fin_entry(op, a3, s31, 'PAID', 30000.00);
  op := pg_temp.fin_op('PAYMENT', 180000.00, 'Pagamento integral do empenho 2026NE900102', u_fin, ne2, DATE '2026-06-30');
  PERFORM pg_temp.fin_entry(op, a1, s12, 'PAID', 180000.00);

  -- 2º semestre
  op := pg_temp.fin_op('COMMITMENT', 120000.00, 'Empenho 2026NE900103 - Agência Comunica Mais Ltda', u_fin, ne3, DATE '2026-07-01');
  PERFORM pg_temp.fin_entry(op, a1, s13, 'COMMITTED', 120000.00);
  op := pg_temp.fin_op('LIQUIDATION', 125000.00, 'Liquidação das turmas do 1º semestre', u_fin, ne4, DATE '2026-07-15');
  PERFORM pg_temp.fin_entry(op, a2, s21, 'LIQUIDATED', 125000.00);
  op := pg_temp.fin_op('PAYMENT', 125000.00, 'Pagamento das turmas do 1º semestre', u_fin, ne4, DATE '2026-07-30');
  PERFORM pg_temp.fin_entry(op, a2, s21, 'PAID', 125000.00);

  -- Método A: transferência entre subações da mesma ação
  op := pg_temp.fin_op('TRANSFER_BETWEEN_SUB_ACTIONS', 50000.00, 'Reforço da Casa Abrigo com saldo dos centros de referência', u_coord, NULL, DATE '2026-08-05');
  PERFORM pg_temp.fin_entry(op, a1, s12, 'BUDGET', -50000.00);
  PERFORM pg_temp.fin_entry(op, a1, s11, 'BUDGET', 50000.00);

  op := pg_temp.fin_op('LIQUIDATION', 100000.00, 'Liquidação da 2ª parcela (abr-jun)', u_fin, ne1, DATE '2026-08-10');
  PERFORM pg_temp.fin_entry(op, a1, s11, 'LIQUIDATED', 100000.00);
  op := pg_temp.fin_op('PAYMENT', 50000.00, 'Pagamento parcial da 2ª parcela', u_fin, ne1, DATE '2026-08-25');
  PERFORM pg_temp.fin_entry(op, a1, s11, 'PAID', 50000.00);

  -- Método B: transferência entre ações (sai da subação e da ação de origem, entra na ação e na subação de destino)
  op := pg_temp.fin_op('TRANSFER_BETWEEN_ACTIONS', 80000.00, 'Remanejamento para os centros de referência', u_coord, NULL, DATE '2026-09-01');
  PERFORM pg_temp.fin_entry(op, a2, s22, 'BUDGET', -80000.00);
  PERFORM pg_temp.fin_entry(op, a2, NULL, 'BUDGET', -80000.00);
  PERFORM pg_temp.fin_entry(op, a1, NULL, 'BUDGET', 80000.00);
  PERFORM pg_temp.fin_entry(op, a1, s12, 'BUDGET', 80000.00);

  op := pg_temp.fin_op('COMMITMENT_CANCELLATION', 20000.00, 'Anulação parcial: redução do escopo da campanha', u_fin, ne3, DATE '2026-09-15');
  PERFORM pg_temp.fin_entry(op, a1, s13, 'COMMITTED', -20000.00);
  op := pg_temp.fin_op('LIQUIDATION', 60000.00, 'Liquidação da 1ª etapa da campanha', u_fin, ne3, DATE '2026-10-01');
  PERFORM pg_temp.fin_entry(op, a1, s13, 'LIQUIDATED', 60000.00);

  op := pg_temp.fin_op('COMMITMENT', 18000.00, 'Empenho 2026NE900106 - Papelaria Central Ltda', u_fin, ne6, DATE '2026-11-20');
  PERFORM pg_temp.fin_entry(op, a3, s32, 'COMMITTED', 18000.00);

  -- ---------------------------------------------------------------- saldos a partir dos lançamentos

  UPDATE finance_commitments c SET
    cancelled_amount = COALESCE((SELECT SUM(o.amount) FROM finance_operations o WHERE o.commitment_id = c.id AND o.method = 'COMMITMENT_CANCELLATION'), 0),
    liquidated_amount = COALESCE((SELECT SUM(o.amount) FROM finance_operations o WHERE o.commitment_id = c.id AND o.method = 'LIQUIDATION'), 0),
    paid_amount = COALESCE((SELECT SUM(o.amount) FROM finance_operations o WHERE o.commitment_id = c.id AND o.method = 'PAYMENT'), 0),
    updated_at = COALESCE((SELECT MAX(o.occurred_at) FROM finance_operations o WHERE o.commitment_id = c.id), c.created_at)
  WHERE c.action_id IN (a1, a2, a3, a4);

  UPDATE finance_sub_actions s SET
    balance = COALESCE((SELECT SUM(e.amount) FROM finance_entries e WHERE e.sub_action_id = s.id AND e.kind = 'BUDGET'), 0),
    committed_amount = COALESCE((SELECT SUM(e.amount) FROM finance_entries e WHERE e.sub_action_id = s.id AND e.kind = 'COMMITTED'), 0),
    liquidated_amount = COALESCE((SELECT SUM(e.amount) FROM finance_entries e WHERE e.sub_action_id = s.id AND e.kind = 'LIQUIDATED'), 0),
    paid_amount = COALESCE((SELECT SUM(e.amount) FROM finance_entries e WHERE e.sub_action_id = s.id AND e.kind = 'PAID'), 0)
  WHERE s.action_id IN (a1, a2, a3, a4);

  UPDATE finance_actions a SET
    total_amount = COALESCE((SELECT SUM(e.amount) FROM finance_entries e WHERE e.action_id = a.id AND e.sub_action_id IS NULL), 0)
  WHERE a.id IN (a1, a2, a3, a4);

  -- Conferência: o distribuído nunca passa do valor total da ação
  IF EXISTS (SELECT 1 FROM finance_actions a WHERE a.id IN (a1, a2, a3, a4)
             AND a.total_amount < (SELECT COALESCE(SUM(s.balance), 0) FROM finance_sub_actions s WHERE s.action_id = a.id)) THEN
    RAISE EXCEPTION 'Saldo distribuído maior que o valor total de alguma ação';
  END IF;
END $$;

COMMIT;
