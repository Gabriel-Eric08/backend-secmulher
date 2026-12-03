-- ==============================================================================
-- Dados de TESTE do módulo de recursos humanos (estagiários)
-- ==============================================================================
-- Cria (em uma transação):
--   - a categoria nativa "Recursos Humanos" (table_reference = 'hr_interns'), se ainda não existir;
--   - leitura, criação e edição em "Recursos Humanos" para a coordenação e leitura para a recepção
--     (usuários do profile "seed", se existirem);
--   - 8 estagiários (CPF 900000001xx a 900000008xx, válidos) com vigências relativas à data em que o
--     script roda: 3 vigentes (um perto do limite legal de 2 anos), 2 vencendo nos próximos 30 dias,
--     1 vencido, 1 a iniciar e 1 desligado antes do fim.
--
-- Rodar:   psql -U <usuario> -d omnibase -f scripts/teste/rh-inserir.sql
-- Remover: psql -U <usuario> -d omnibase -f scripts/teste/rh-remover.sql
-- Recusa rodar se os dados de teste já existirem.

DO $$
DECLARE
  u_admin UUID := (SELECT id FROM users WHERE name = 'Administrador' ORDER BY created_at LIMIT 1);
  u_coord UUID := (SELECT id FROM users WHERE email = 'coordenacao@secmulher.demo');
  u_recep UUID := (SELECT id FROM users WHERE email = 'recepcao@secmulher.demo');
  cat UUID;
  -- Hoje no horário de Recife
  d0 DATE := (now() AT TIME ZONE 'America/Recife')::date;
BEGIN
  IF EXISTS (SELECT 1 FROM hr_interns WHERE cpf LIKE '9000000%') THEN
    RAISE EXCEPTION 'Dados de teste de RH já existem; rode scripts/teste/rh-remover.sql antes';
  END IF;
  u_admin := COALESCE(u_admin, u_coord);

  SELECT id INTO cat FROM categories WHERE table_reference = 'hr_interns' ORDER BY created_at LIMIT 1;
  IF cat IS NULL THEN
    INSERT INTO categories (name, entity_type, table_reference) VALUES ('Recursos Humanos', 'native', 'hr_interns') RETURNING id INTO cat;
  END IF;
  INSERT INTO permissions (user_id, category_id, can_read, can_create, can_update, can_delete)
  SELECT u, cat, TRUE, w, w, FALSE
  FROM (VALUES (u_coord, TRUE), (u_recep, FALSE)) AS x(u, w)
  WHERE u IS NOT NULL
  ON CONFLICT (user_id, category_id) DO NOTHING;

  INSERT INTO hr_interns (name, cpf, birth_date, email, phone, institution, course, course_period, integration_agency,
                          department, supervisor_name, weekly_hours, stipend, contract_start, contract_end,
                          terminated_on, termination_reason, notes, created_by)
  VALUES
    -- Vigente, na metade do contrato
    ('Ana Beatriz Lima', '90000000175', '2003-04-12', 'ana.lima@estagio.demo', '81991110001',
     'UFPE', 'Direito', '7º período', 'CIEE', 'Assessoria Jurídica', 'Dra. Patrícia Moura', 30, 1125.69,
     d0 - 200, d0 + 165, NULL, NULL, NULL, u_admin),
    -- Vencendo em 12 dias
    ('Bruno Henrique Souza', '90000000256', '2001-09-30', 'bruno.souza@estagio.demo', '81991110002',
     'UNICAP', 'Psicologia', '9º período', 'CIEE', 'Atendimento Psicossocial', 'Juliana Freitas', 30, 1125.69,
     d0 - 353, d0 + 12, NULL, NULL, 'Interesse em prorrogar por mais 6 meses.', u_admin),
    -- Vencendo em 28 dias
    ('Carla Mendes', '90000000337', '2002-01-18', 'carla.mendes@estagio.demo', '81991110003',
     'UFPE', 'Serviço Social', '6º período', NULL, 'Atendimento Psicossocial', 'Rita de Cássia Alves', 20, 787.98,
     d0 - 337, d0 + 28, NULL, NULL, NULL, u_admin),
    -- Vencido há 5 dias, sem prorrogação nem desligamento
    ('Diego Alves', '90000000418', '2000-11-05', 'diego.alves@estagio.demo', '81991110004',
     'UPE', 'Administração', '8º período', 'IEL', 'Financeiro', 'Marcos Tavares', 30, 1125.69,
     d0 - 370, d0 - 5, NULL, NULL, 'Aguardando termo aditivo assinado.', u_admin),
    -- Vigente, começou há um mês
    ('Elisa Ramos', '90000000507', '2004-06-22', 'elisa.ramos@estagio.demo', '81991110005',
     'UNICAP', 'Comunicação Social', '4º período', 'CIEE', 'Comunicação', 'Fábio Nascimento', 20, 787.98,
     d0 - 30, d0 + 335, NULL, NULL, NULL, u_admin),
    -- A iniciar em 10 dias
    ('Fernanda Costa', '90000000680', '2003-12-01', 'fernanda.costa@estagio.demo', '81991110006',
     'UFRPE', 'Pedagogia', '5º período', NULL, 'Cursos e Capacitação', 'Luciana Prado', 20, 787.98,
     d0 + 10, d0 + 375, NULL, NULL, NULL, u_admin),
    -- Desligado antes do fim da vigência
    ('Gabriela Nunes', '90000000760', '2002-08-14', 'gabriela.nunes@estagio.demo', '81991110007',
     'UFPE', 'Sistemas de Informação', '6º período', 'CIEE', 'Tecnologia da Informação', 'Renato Barros', 30, 1125.69,
     d0 - 180, d0 + 185, d0 - 40, 'Aprovada em processo seletivo de outra instituição.', NULL, u_admin),
    -- Vigente, perto do limite legal de 2 anos
    ('Helena Duarte', '90000000841', '2005-02-27', 'helena.duarte@estagio.demo', '81991110008',
     'IFPE', 'Técnico em Administração', '3º módulo', NULL, 'Recepção', 'Sônia Ribeiro', 20, 650.00,
     d0 - 660, d0 + 60, NULL, NULL, 'Contrato já prorrogado uma vez; não pode passar de 2 anos.', u_admin);
END $$;
