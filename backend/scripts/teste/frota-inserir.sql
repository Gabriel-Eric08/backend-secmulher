-- ==============================================================================
-- Dados de TESTE do módulo de frotas
-- ==============================================================================
-- Cria (em uma transação):
--   - a categoria nativa "Frota" (table_reference = 'fleet_trips'), se ainda não existir;
--   - leitura, criação e edição em "Frota" para a recepção e leitura para a assistente social
--     (usuários do profile "seed", se existirem);
--   - 3 motoristas (CNH 90000000001 a 90000000003): um com a CNH vencendo em 20 dias e um desativado
--     com a CNH vencida;
--   - 4 veículos (placas DEM1A01 a DEM4D04), um desativado;
--   - 7 viagens relativas à data em que o script roda: 3 concluídas, 1 cancelada, 1 em andamento
--     (saiu há 2 horas) e 2 agendadas, com participantes servidoras, atendidas e pessoas externas.
-- Depende dos usuários e atendidas do profile "seed"; sem eles, a autoria fica vazia e as viagens
-- ficam sem participantes desse tipo.
--
-- Rodar:   psql -U <usuario> -d omnibase -f scripts/teste/frota-inserir.sql
-- Remover: psql -U <usuario> -d omnibase -f scripts/teste/frota-remover.sql
-- Recusa rodar se os dados de teste já existirem.

DO $$
DECLARE
  u_admin UUID := (SELECT id FROM users WHERE name = 'Administrador' ORDER BY created_at LIMIT 1);
  u_coord UUID := (SELECT id FROM users WHERE email = 'coordenacao@secmulher.demo');
  u_psi UUID := (SELECT id FROM users WHERE email = 'psicologia@secmulher.demo');
  u_social UUID := (SELECT id FROM users WHERE email = 'assistencia@secmulher.demo');
  u_recep UUID := (SELECT id FROM users WHERE email = 'recepcao@secmulher.demo');
  u_cursos UUID := (SELECT id FROM users WHERE email = 'cursos@secmulher.demo');
  c1 UUID; c2 UUID; c3 UUID; c4 UUID;
  cat UUID;
  d_marcos UUID; d_sandra UUID; d_jose UUID;
  v_van UUID; v_spin UUID; v_logan UUID; v_gol UUID;
  t UUID;
  now_ TIMESTAMPTZ := date_trunc('minute', now());
  -- Meia-noite de hoje no horário de Recife
  d0 TIMESTAMPTZ := date_trunc('day', now() AT TIME ZONE 'America/Recife') AT TIME ZONE 'America/Recife';
BEGIN
  IF EXISTS (SELECT 1 FROM fleet_vehicles WHERE plate LIKE 'DEM%')
     OR EXISTS (SELECT 1 FROM fleet_drivers WHERE license_number LIKE '9000000000%') THEN
    RAISE EXCEPTION 'Dados de teste da frota já existem; rode scripts/teste/frota-remover.sql antes';
  END IF;
  u_admin := COALESCE(u_admin, u_coord);
  u_coord := COALESCE(u_coord, u_admin);
  u_recep := COALESCE(u_recep, u_coord);

  SELECT id INTO c1 FROM clients ORDER BY created_at, nome LIMIT 1 OFFSET 0;
  SELECT id INTO c2 FROM clients ORDER BY created_at, nome LIMIT 1 OFFSET 1;
  SELECT id INTO c3 FROM clients ORDER BY created_at, nome LIMIT 1 OFFSET 2;
  SELECT id INTO c4 FROM clients ORDER BY created_at, nome LIMIT 1 OFFSET 3;

  -- Categoria de acesso do módulo
  SELECT id INTO cat FROM categories WHERE table_reference = 'fleet_trips' ORDER BY created_at LIMIT 1;
  IF cat IS NULL THEN
    INSERT INTO categories (name, entity_type, table_reference) VALUES ('Frota', 'native', 'fleet_trips') RETURNING id INTO cat;
  END IF;
  INSERT INTO permissions (user_id, category_id, can_read, can_create, can_update, can_delete)
  SELECT u, cat, TRUE, w, w, FALSE
  FROM (VALUES (u_recep, TRUE), (u_social, FALSE)) AS x(u, w)
  WHERE u IS NOT NULL AND u <> u_coord
  ON CONFLICT (user_id, category_id) DO NOTHING;

  -- Motoristas
  INSERT INTO fleet_drivers (name, phone, license_number, license_category, license_expiry, notes, created_by, created_at)
    VALUES ('Marcos Vieira', '(81) 99000-0001', '90000000001', 'D', (d0 + interval '2 years')::date, 'Motorista titular da van', u_coord, now_ - interval '120 days')
    RETURNING id INTO d_marcos;
  INSERT INTO fleet_drivers (name, phone, license_number, license_category, license_expiry, notes, created_by, created_at)
    VALUES ('Sandra Lopes', '(81) 99000-0002', '90000000002', 'B', (d0 + interval '20 days')::date, 'CNH em renovação', u_coord, now_ - interval '120 days')
    RETURNING id INTO d_sandra;
  INSERT INTO fleet_drivers (name, phone, license_number, license_category, license_expiry, notes, is_active, created_by, created_at)
    VALUES ('José Ferreira', '(81) 99000-0003', '90000000003', 'D', (d0 - interval '45 days')::date, 'Afastado; CNH vencida', FALSE, u_coord, now_ - interval '300 days')
    RETURNING id INTO d_jose;

  -- Veículos (hodômetro = último registrado nas viagens abaixo)
  INSERT INTO fleet_vehicles (plate, brand, model, year, color, capacity, odometer_km, notes, created_by, created_at)
    VALUES ('DEM1A01', 'Fiat', 'Ducato Minibus', 2022, 'Branca', 15, 41480, 'Van para mutirões e cursos', u_coord, now_ - interval '120 days')
    RETURNING id INTO v_van;
  INSERT INTO fleet_vehicles (plate, brand, model, year, color, capacity, odometer_km, created_by, created_at)
    VALUES ('DEM2B02', 'Chevrolet', 'Spin', 2021, 'Prata', 6, 28560, u_coord, now_ - interval '120 days')
    RETURNING id INTO v_spin;
  INSERT INTO fleet_vehicles (plate, brand, model, year, color, capacity, odometer_km, created_by, created_at)
    VALUES ('DEM3C03', 'Renault', 'Logan', 2020, 'Preta', 4, 15062, u_coord, now_ - interval '120 days')
    RETURNING id INTO v_logan;
  INSERT INTO fleet_vehicles (plate, brand, model, year, color, capacity, odometer_km, notes, is_active, created_by, created_at)
    VALUES ('DEM4D04', 'Volkswagen', 'Gol', 2015, 'Branca', 4, 182300, 'Baixado: motor condenado', FALSE, u_coord, now_ - interval '400 days')
    RETURNING id INTO v_gol;

  -- 1) Concluída há 20 dias: mutirão no interior
  INSERT INTO fleet_trips (status, purpose, description, departure_location, destination, departure_at, return_at, driver_id, vehicle_id,
    actual_departure_at, actual_return_at, start_odometer_km, end_odometer_km, completion_notes, created_by, created_at, updated_at)
  VALUES ('COMPLETED', 'Mutirão de atendimento em Caruaru', 'Atendimento psicossocial no centro de referência de Caruaru',
    'Sede da Secretaria - Recife', 'Centro de Referência da Mulher - Caruaru',
    d0 - interval '20 days' + interval '7 hours', d0 - interval '20 days' + interval '18 hours', d_marcos, v_van,
    d0 - interval '20 days' + interval '7 hours 10 minutes', d0 - interval '20 days' + interval '18 hours 40 minutes', 41200, 41480,
    '22 atendimentos realizados. Retorno com atraso por trânsito na BR-232.', u_recep, now_ - interval '27 days', d0 - interval '20 days' + interval '18 hours 45 minutes')
  RETURNING id INTO t;
  INSERT INTO fleet_trip_participants (trip_id, participant_type, user_id, client_id, name, phone, document, notes)
  SELECT t, 'USER', id, NULL, name, NULL, NULL, NULL FROM users WHERE id IN (u_psi, u_social);
  INSERT INTO fleet_trip_participants (trip_id, participant_type, user_id, client_id, name, phone)
  SELECT t, 'CLIENT', NULL, id, nome, telefone FROM clients WHERE id IN (c1, c2);

  -- 2) Concluída há 12 dias: acompanhamento a audiência
  INSERT INTO fleet_trips (status, purpose, description, departure_location, destination, departure_at, return_at, driver_id, vehicle_id,
    actual_departure_at, actual_return_at, start_odometer_km, end_odometer_km, completion_notes, created_by, created_at, updated_at)
  VALUES ('COMPLETED', 'Acompanhamento de atendida a audiência', 'Audiência de medida protetiva',
    'Sede da Secretaria - Recife', 'Fórum de Olinda',
    d0 - interval '12 days' + interval '8 hours', d0 - interval '12 days' + interval '13 hours', d_sandra, v_spin,
    d0 - interval '12 days' + interval '8 hours', d0 - interval '12 days' + interval '12 hours 30 minutes', 28500, 28560,
    NULL, u_recep, now_ - interval '15 days', d0 - interval '12 days' + interval '12 hours 35 minutes')
  RETURNING id INTO t;
  INSERT INTO fleet_trip_participants (trip_id, participant_type, user_id, name)
  SELECT t, 'USER', id, name FROM users WHERE id = u_social;
  INSERT INTO fleet_trip_participants (trip_id, participant_type, client_id, name, phone)
  SELECT t, 'CLIENT', id, nome, telefone FROM clients WHERE id = c3;

  -- 3) Cancelada: visita domiciliar remarcada
  INSERT INTO fleet_trips (status, purpose, departure_location, destination, departure_at, return_at, driver_id, vehicle_id,
    cancellation_reason, cancelled_at, cancelled_by, created_by, created_at, updated_at)
  VALUES ('CANCELLED', 'Visita domiciliar', 'Sede da Secretaria - Recife', 'Bairro do Ibura - Recife',
    d0 - interval '6 days' + interval '14 hours', d0 - interval '6 days' + interval '17 hours', d_sandra, v_logan,
    'Atendida pediu para remarcar a visita', d0 - interval '7 days' + interval '16 hours', u_recep,
    u_recep, now_ - interval '10 days', d0 - interval '7 days' + interval '16 hours')
  RETURNING id INTO t;
  INSERT INTO fleet_trip_participants (trip_id, participant_type, user_id, name)
  SELECT t, 'USER', id, name FROM users WHERE id = u_social;

  -- 4) Concluída há 3 dias: entrega de materiais
  INSERT INTO fleet_trips (status, purpose, departure_location, destination, departure_at, return_at, driver_id, vehicle_id,
    actual_departure_at, actual_return_at, start_odometer_km, end_odometer_km, completion_notes, created_by, created_at, updated_at)
  VALUES ('COMPLETED', 'Entrega de materiais da campanha', 'Almoxarifado - Recife', 'Centro de Referência - Jaboatão dos Guararapes',
    d0 - interval '3 days' + interval '9 hours', d0 - interval '3 days' + interval '12 hours', d_marcos, v_logan,
    d0 - interval '3 days' + interval '9 hours 5 minutes', d0 - interval '3 days' + interval '11 hours 50 minutes', 15000, 15062,
    'Materiais entregues e conferidos pela coordenação local.', u_recep, now_ - interval '5 days', d0 - interval '3 days' + interval '11 hours 55 minutes');

  -- 5) Em andamento: saiu há 2 horas
  INSERT INTO fleet_trips (status, purpose, description, departure_location, destination, departure_at, return_at, driver_id, vehicle_id,
    actual_departure_at, start_odometer_km, created_by, created_at, updated_at)
  VALUES ('IN_PROGRESS', 'Oficina de capacitação em Olinda', 'Oficina de empreendedorismo para atendidas',
    'Sede da Secretaria - Recife', 'Associação de Moradores de Peixinhos - Olinda',
    now_ - interval '2 hours', now_ + interval '4 hours', d_marcos, v_van,
    now_ - interval '2 hours', 41480, u_recep, now_ - interval '4 days', now_ - interval '2 hours')
  RETURNING id INTO t;
  INSERT INTO fleet_trip_participants (trip_id, participant_type, user_id, name)
  SELECT t, 'USER', id, name FROM users WHERE id = u_cursos;
  INSERT INTO fleet_trip_participants (trip_id, participant_type, name, phone, document, notes)
  VALUES (t, 'EXTERNAL', 'Luciana Barros', '(81) 98000-1234', 'RG 0.000.001 SDS/PE', 'Facilitadora convidada');

  -- 6) Agendada para daqui a 2 dias (viagem de dois dias)
  INSERT INTO fleet_trips (status, purpose, description, departure_location, destination, departure_at, return_at, driver_id, vehicle_id,
    created_by, created_at, updated_at)
  VALUES ('SCHEDULED', 'Visita técnica ao Centro de Referência de Petrolina', 'Reunião com a rede de proteção do Sertão',
    'Sede da Secretaria - Recife', 'Centro de Referência da Mulher - Petrolina',
    d0 + interval '2 days' + interval '5 hours', d0 + interval '3 days' + interval '20 hours', d_sandra, v_spin,
    u_coord, now_ - interval '1 day', now_ - interval '1 day')
  RETURNING id INTO t;
  INSERT INTO fleet_trip_participants (trip_id, participant_type, user_id, name)
  SELECT t, 'USER', id, name FROM users WHERE id = u_coord;
  INSERT INTO fleet_trip_participants (trip_id, participant_type, name, phone, document, notes)
  VALUES (t, 'EXTERNAL', 'Rogério Santana', '(87) 98000-5678', 'CPF 000.000.001-91', 'Representante do conselho municipal');

  -- 7) Agendada para daqui a 7 dias: transporte para curso
  INSERT INTO fleet_trips (status, purpose, departure_location, destination, departure_at, return_at, driver_id, vehicle_id,
    created_by, created_at, updated_at)
  VALUES ('SCHEDULED', 'Transporte de atendidas para o curso de costura', 'Sede da Secretaria - Recife', 'Escola Técnica Profissionaliza - Recife',
    d0 + interval '7 days' + interval '7 hours 30 minutes', d0 + interval '7 days' + interval '12 hours 30 minutes', d_marcos, v_van,
    u_recep, now_, now_)
  RETURNING id INTO t;
  INSERT INTO fleet_trip_participants (trip_id, participant_type, user_id, name)
  SELECT t, 'USER', id, name FROM users WHERE id = u_cursos;
  INSERT INTO fleet_trip_participants (trip_id, participant_type, client_id, name, phone)
  SELECT t, 'CLIENT', id, nome, telefone FROM clients WHERE id IN (c1, c3, c4);
END $$;
