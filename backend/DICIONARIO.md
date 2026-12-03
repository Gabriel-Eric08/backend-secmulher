# Dicionário da aplicação OmniBase

Referência de **tudo o que existe na aplicação**: tabelas e colunas, valores de domínio (enums), rotas da API e termos do negócio. O [README](README.md) explica como usar; este arquivo descreve **o que cada coisa é**.

> **Regra do projeto:** toda mudança em tabela, coluna, enum, rota ou regra de negócio atualiza este dicionário na mesma entrega (ver [`CLAUDE.md`](../CLAUDE.md)).

## Sumário

- [Convenções](#convenções)
- [Módulos](#módulos)
- [Tabelas do core](#tabelas-do-core)
- [Tabelas do módulo financeiro](#tabelas-do-módulo-financeiro)
- [Tabelas do módulo de frotas](#tabelas-do-módulo-de-frotas)
- [Tabelas do módulo de emendas](#tabelas-do-módulo-de-emendas)
- [Tabelas do módulo de tarefas](#tabelas-do-módulo-de-tarefas)
- [Tabelas do módulo de recursos humanos](#tabelas-do-módulo-de-recursos-humanos)
- [Valores de domínio (enums)](#valores-de-domínio-enums)
- [Rotas da API](#rotas-da-api)
- [Glossário](#glossário)

---

## Convenções

| Item | Convenção |
|---|---|
| Schema | Mantido em `src/main/resources/db/init.sql`, idempotente (pode rodar várias vezes). O Hibernate só valida (`ddl-auto=validate`). |
| Chave primária | `id UUID` gerado por `gen_random_uuid()` em todas as tabelas. |
| Datas e horas | `TIMESTAMP WITH TIME ZONE` para momentos (`created_at`, `updated_at`, `occurred_at`); `DATE` para datas de negócio (ex.: `operation_date`). |
| Valores monetários | `NUMERIC(15,2)`: até 13 dígitos inteiros e 2 casas decimais. Na API, números JSON (ex.: `1500.50`). |
| Datas na API | `AAAA-MM-DD` (ISO). |
| Códigos únicos | Códigos de ação/subação e números de empenho são únicos **sem diferenciar maiúsculas** (índice em `LOWER(...)`). |
| Imutabilidade | Linha do tempo (`activities_ledger`) e histórico financeiro (`finance_operations`, `finance_entries`) nunca são editados nem apagados. |
| Autenticação | Todas as rotas exigem `Authorization: Bearer <token>`, exceto `POST /auth/login`. |
| Erros | Formato `ProblemDetail` (`status`, `title`, `detail`, `errors`). 400 validação, 401 sem token, 403 sem permissão, 404 não encontrado, 409 conflito, 422 regra de negócio. |

---

## Módulos

| Módulo | Pacote | Conteúdo |
|---|---|---|
| core | `com.secmulher.modules.core` | Usuários, autenticação, categorias, permissões, clientes, entidades dinâmicas, linha do tempo, documentos. |
| finance | `com.secmulher.modules.finance` | Ações, subações, operações orçamentárias (Métodos A/B/C) e execução da despesa (empenho, liquidação, pagamento). |
| fleet | `com.secmulher.modules.fleet` | Frotas: motoristas, veículos, viagens e participantes; agenda dos motoristas e disponibilidade. |
| amendments | `com.secmulher.modules.amendments` | Emendas parlamentares: dados da planilha de emendas (LOA), setores responsáveis, pendências (impedimentos e esperas) e linha do tempo de cada emenda. |
| tasks | `com.secmulher.modules.tasks` | Trilha de metas: metas, tarefas e subtarefas com prazo, prioridade e responsável, pendências (impedimentos e esperas), pausa e histórico de atividades. Rotas em `/tasks` e `/tasks/goals`. |
| hr | `com.secmulher.modules.hr` | Recursos humanos: estagiários e vigência dos contratos. Rotas em `/hr/interns`. |

---

## Tabelas do core

### `users` — usuários do sistema

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `name` | VARCHAR(255) | sim | Nome exibido. |
| `email` | VARCHAR(255) | sim | E-mail de login (único). |
| `password_hash` | VARCHAR(255) | sim | Senha em BCrypt. Nunca sai na API. |
| `is_global_admin` | BOOLEAN | não | Administrador global: acesso total, sem depender de permissões. Padrão `false`. |
| `is_active` | BOOLEAN | não | Usuário inativo não faz login e perde o acesso na hora, mesmo com token válido. Padrão `true`. |
| `created_at` / `updated_at` | TIMESTAMPTZ | não | Criação e última alteração. |

### `categories` — lista oficial do que existe no sistema

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `name` | VARCHAR(255) | sim | Nome (único). Ex.: "Mulheres", "Cursos", "Financeiro". |
| `entity_type` | VARCHAR(50) | sim | `native` (tabela própria) ou `dynamic` (registros em `dynamic_entities`). |
| `table_reference` | VARCHAR(100) | sim | Tabela dos registros. Nativas: `clients` (clientes), `finance_actions` (módulo financeiro) ou `fleet_trips` (módulo de frotas). Dinâmicas: `dynamic_entities`. |
| `is_active` | BOOLEAN | não | Categoria desativada. Padrão `true`. |
| `created_at` | TIMESTAMPTZ | não | Criação. |

### `permissions` — matriz usuário × categoria

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `user_id` | UUID → `users` | sim | Usuário. Apagado em cascata com o usuário. |
| `category_id` | UUID → `categories` | sim | Categoria. Apagado em cascata com a categoria. |
| `can_read` / `can_create` / `can_update` / `can_delete` | BOOLEAN | não | O que o usuário pode fazer na categoria. Padrão `false`. |
| `allowed_columns` | JSONB | não | Colunas visíveis/editáveis: `{"read": [...], "write": [...]}`. Sem a chave, todas as colunas. |
| `max_confidentiality` | VARCHAR(20) | sim | Nível máximo de sigilo de documento acessível (`ConfidentialityLevel`). Padrão `INTERNAL`. |
| `allowed_activity_types` | JSONB | não | Keys dos tipos de registro manual que o usuário pode lançar; `NULL` = todos. |
| `created_at` | TIMESTAMPTZ | não | Criação. |

Restrição: `UNIQUE(user_id, category_id)`.

### `clients` — pessoas atendidas (categoria nativa)

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `nome` | VARCHAR(255) | sim | Nome da atendida. |
| `data_nascimento` | DATE | não | Data de nascimento (não pode ser futura). |
| `telefone` | VARCHAR(50) | não | Telefone de contato. |
| `sob_risco` | BOOLEAN | não | Indica situação de risco. Padrão `false`. |
| `created_by` | UUID → `users` | não | Quem cadastrou (`NULL` se o usuário foi apagado). |
| `created_at` / `updated_at` | TIMESTAMPTZ | não | Criação e última alteração. |

### `dynamic_entities` — registros das categorias dinâmicas

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `category_id` | UUID → `categories` | sim | Categoria do registro (`RESTRICT`: a categoria não sai enquanto houver registros). |
| `custom_fields` | JSONB | sim | Valores dos campos, pela `field_key` definida em `category_fields`. Índice GIN para buscas. |
| `created_by` | UUID → `users` | não | Quem cadastrou. |
| `created_at` / `updated_at` | TIMESTAMPTZ | não | Criação e última alteração. |

### `category_fields` — campos (formulário) de cada categoria dinâmica

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `category_id` | UUID → `categories` | sim | Categoria dona do campo (cascata). |
| `field_key` | VARCHAR(100) | sim | Chave usada no JSONB (ex.: `bairro`). Única por categoria. |
| `label` | VARCHAR(255) | sim | Rótulo exibido (ex.: "Bairro"). |
| `field_type` | VARCHAR(20) | sim | Tipo do valor (`FieldType`). |
| `is_required` | BOOLEAN | não | Campo obrigatório. Padrão `false`. |
| `options` | JSONB | não | Opções válidas quando `field_type = LIST`. |
| `position` | INTEGER | não | Ordem de exibição. |
| `created_at` | TIMESTAMPTZ | não | Criação. |

### `activities_ledger` — linha do tempo e auditoria (imutável)

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `entity_type` | VARCHAR(100) | sim | Tabela do registro (`clients` ou `dynamic_entities`). |
| `entity_id` | UUID | sim | Registro dentro da tabela (sem FK: o histórico sobrevive à exclusão do registro). |
| `user_id` | UUID → `users` | não | Quem fez a ação no sistema. |
| `action_type` | VARCHAR(50) | sim | Tipo do evento (`ActivityType`). |
| `activity_type_id` | UUID → `activity_types` | não | Tipo configurável, quando `action_type = MANUAL`. |
| `activity_type_label` | VARCHAR(255) | não | Nome do tipo **no momento do registro** (renomear o tipo não altera o histórico). |
| `description` | TEXT | não | Texto livre. |
| `changes` | JSONB | não | O que mudou: `{"campo": {"antigo": ..., "novo": ...}}`. |
| `responsible_employee` | VARCHAR(255) | não | Funcionária que realizou o atendimento (pode não ser usuária do sistema). |
| `occurred_at` | TIMESTAMPTZ | sim | Quando a atividade aconteceu (pode ser anterior ao registro). |
| `created_at` | TIMESTAMPTZ | não | Quando foi registrada. |

### `activity_types` — tipos de registro manual por categoria

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `category_id` | UUID → `categories` | sim | Categoria (cascata). |
| `key` | VARCHAR(100) | sim | Identificador estável (`^[a-z][a-z0-9_]*$`), único na categoria e imutável. |
| `label` | VARCHAR(255) | sim | Nome exibido. |
| `description` | TEXT | não | Descrição. |
| `color` | VARCHAR(20) | não | Cor de exibição (ex.: `#5b2a86`). |
| `position` | INTEGER | não | Ordem. |
| `is_active` | BOOLEAN | não | Tipo desativado não aparece para lançamento. |
| `created_at` | TIMESTAMPTZ | não | Criação. |

### `files` — documentos e anexos

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `entity_type` / `entity_id` | VARCHAR(100) / UUID | sim | Registro dono do documento (mesmo padrão da linha do tempo). |
| `uploaded_by` | UUID → `users` | não | Quem enviou. |
| `original_name` | VARCHAR(255) | sim | Nome original do arquivo (só metadado). |
| `storage_path` | VARCHAR(500) | sim | Caminho no armazenamento (nome UUID dentro de `STORAGE_PATH`). |
| `file_size_bytes` | BIGINT | não | Tamanho. |
| `content_type` | VARCHAR(255) | não | Tipo MIME. |
| `confidentiality_level` | VARCHAR(20) | sim | Sigilo (`ConfidentialityLevel`). Padrão `RESTRICTED`. |
| `uploaded_at` | TIMESTAMPTZ | não | Envio. |

---

## Tabelas do módulo financeiro

Relações:

```
finance_actions 1─N finance_sub_actions 1─N finance_commitments
       │                    │                     │
       └──────── finance_entries N─1 finance_operations ┘ (commitment_id)
```

### `finance_actions` — ações orçamentárias

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `code` | VARCHAR(50) | sim | Código da ação, único (sem diferenciar maiúsculas). |
| `name` | VARCHAR(255) | sim | Nome. |
| `description` | TEXT | não | Descrição. |
| `total_amount` | NUMERIC(15,2) | sim | **Valor total atual** da ação = soma dos lançamentos `BUDGET` sem subação. Nunca negativo. Só muda por operação. |
| `is_active` | BOOLEAN | sim | Inativa não recebe empenhos, transferências, TAC nem distribuição. |
| `created_by` | UUID → `users` | não | Quem cadastrou. |
| `created_at` / `updated_at` | TIMESTAMPTZ | não | Criação e última alteração. |

Derivados (não gravados): **distribuído** = soma de `balance` das subações; **saldo a distribuir** = `total_amount` − distribuído; **empenhado/liquidado/pago** = soma das subações; **disponível** = `total_amount` − empenhado.

### `finance_sub_actions` — subações (fatias da ação)

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `action_id` | UUID → `finance_actions` | sim | Ação dona (cascata ao excluir a ação, o que só acontece sem movimentação). |
| `code` | VARCHAR(50) | sim | Código, único **em todo o sistema**. |
| `name` | VARCHAR(255) | sim | Nome. |
| `description` | TEXT | não | Descrição. |
| `balance` | NUMERIC(15,2) | sim | **Dotação atual** = soma dos lançamentos `BUDGET` da subação. |
| `committed_amount` | NUMERIC(15,2) | sim | Empenhado líquido (empenhos − anulações). |
| `liquidated_amount` | NUMERIC(15,2) | sim | Liquidado. |
| `paid_amount` | NUMERIC(15,2) | sim | Pago. |
| `is_active` | BOOLEAN | sim | Inativa não recebe empenhos nem transferências; empenhos existentes continuam podendo ser liquidados, pagos e anulados. |
| `created_by` | UUID → `users` | não | Quem cadastrou. |
| `created_at` / `updated_at` | TIMESTAMPTZ | não | Criação e última alteração. |

Restrição `ck_finance_sub_actions_execution`: `0 <= paid_amount <= liquidated_amount <= committed_amount <= balance`. **Disponível** (derivado) = `balance` − `committed_amount`.

### `finance_operations` — operações (imutáveis)

Cada ação do usuário que movimenta valores gera uma linha aqui e um ou mais lançamentos em `finance_entries`.

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `number` | BIGSERIAL | sim | Número sequencial da operação (ordem de registro). |
| `method` | VARCHAR(40) | sim | Tipo da operação (`FinanceOperationMethod`). |
| `amount` | NUMERIC(15,2) | sim | Valor da operação (> 0). |
| `description` | TEXT | não | Justificativa/descrição. Nas operações de empenho, se vazia, recebe um texto padrão. |
| `commitment_id` | UUID → `finance_commitments` | não | Empenho, nas operações de empenho, anulação, liquidação e pagamento. |
| `performed_by` | UUID → `users` | não | Quem registrou. |
| `operation_date` | DATE | sim | **Data real** da operação (informada pelo usuário; padrão: dia do registro). Define os saldos em cada dia e a ordem dos históricos. Não pode ser futura. |
| `occurred_at` | TIMESTAMPTZ | sim | **Momento do registro** no sistema (na API: `registeredAt`). |

### `finance_entries` — lançamentos (imutáveis)

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `operation_id` | UUID → `finance_operations` | sim | Operação que gerou o lançamento. |
| `action_id` | UUID → `finance_actions` | sim | Ação afetada. |
| `sub_action_id` | UUID → `finance_sub_actions` | não | Subação afetada. `NULL` = lançamento no valor total da ação. |
| `kind` | VARCHAR(20) | sim | O que o lançamento altera (`FinanceEntryKind`). Lançamentos sem subação são sempre `BUDGET`. |
| `amount` | NUMERIC(15,2) | sim | Valor com sinal: positivo entra, negativo sai (≠ 0). |

Os campos de saldo gravados (`total_amount`, `balance`, `committed_amount`...) são sempre a soma destes lançamentos; somá-los até uma `operation_date` dá o valor naquele dia.

### `finance_commitments` — empenhos

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `number` | VARCHAR(50) | sim | Número da nota de empenho (ex.: `2026NE000123`), único. |
| `commitment_date` | DATE | sim | Data real do empenho (igual à `operation_date` da operação de empenho). |
| `sub_action_id` | UUID → `finance_sub_actions` | sim | Subação empenhada. |
| `action_id` | UUID → `finance_actions` | sim | Ação da subação (cópia para consultas). |
| `creditor` | VARCHAR(255) | sim | Favorecido (credor). |
| `description` | TEXT | não | Objeto do empenho. |
| `amount` | NUMERIC(15,2) | sim | Valor original empenhado (> 0, não muda). |
| `cancelled_amount` | NUMERIC(15,2) | sim | Total anulado. |
| `liquidated_amount` | NUMERIC(15,2) | sim | Total liquidado. |
| `paid_amount` | NUMERIC(15,2) | sim | Total pago. |
| `created_by` | UUID → `users` | não | Quem registrou. |
| `created_at` / `updated_at` | TIMESTAMPTZ | não | Criação e última alteração. |

Restrição `ck_finance_commitments_execution`: `paid_amount <= liquidated_amount <= amount − cancelled_amount`. Derivados: **empenhado** = `amount` − `cancelled_amount`; **a liquidar** = empenhado − liquidado; **a pagar** = liquidado − pago; **situação** (`CommitmentStatus`).

---

## Tabelas do módulo de frotas

Relações:

```
fleet_drivers 1─N fleet_trips N─1 fleet_vehicles
                       │
                       1─N fleet_trip_participants ──> users / clients (opcional)
```

### `fleet_drivers` — motoristas

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `name` | VARCHAR(255) | sim | Nome do motorista. |
| `phone` | VARCHAR(50) | não | Telefone. |
| `license_number` | VARCHAR(20) | sim | Número da CNH (9 a 11 dígitos), único. |
| `license_category` | VARCHAR(5) | sim | Categoria da CNH: `A`, `B`, `C`, `D`, `E`, `AB`, `AC`, `AD` ou `AE`. |
| `license_expiry` | DATE | sim | Validade da CNH. Motorista com CNH vencida até o dia da volta não pode ser escalado. |
| `user_id` | UUID → `users` | não | Usuário do sistema vinculado (único). Esse usuário vê a própria agenda em `/fleet/trips/mine`. |
| `notes` | TEXT | não | Observações. |
| `is_active` | BOOLEAN | sim | Inativo não pode ser escalado. |
| `created_by` | UUID → `users` | não | Quem cadastrou. |
| `created_at` / `updated_at` | TIMESTAMPTZ | não | Criação e última alteração. |

### `fleet_vehicles` — veículos

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `plate` | VARCHAR(10) | sim | Placa, única, sem hífen e em maiúsculas (padrão antigo `ABC1234` ou Mercosul `ABC1D23`). |
| `brand` | VARCHAR(100) | não | Marca. |
| `model` | VARCHAR(100) | sim | Modelo. |
| `year` | INTEGER | não | Ano. |
| `color` | VARCHAR(50) | não | Cor. |
| `capacity` | INTEGER | sim | Lugares para **passageiros**, sem contar o motorista (> 0). Limita os participantes da viagem. |
| `odometer_km` | INTEGER | sim | Quilometragem atual (≥ 0). Avança ao concluir uma viagem; pode ser corrigida na edição do veículo. |
| `notes` | TEXT | não | Observações. |
| `is_active` | BOOLEAN | sim | Inativo não pode ser escalado. |
| `created_by` | UUID → `users` | não | Quem cadastrou. |
| `created_at` / `updated_at` | TIMESTAMPTZ | não | Criação e última alteração. |

### `fleet_trips` — viagens

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `number` | BIGSERIAL | sim | Número sequencial da viagem. |
| `status` | VARCHAR(20) | sim | Situação (`TripStatus`). Padrão `SCHEDULED`. |
| `purpose` | VARCHAR(255) | sim | Motivo/título da viagem. |
| `description` | TEXT | não | Descrição. |
| `departure_location` | VARCHAR(255) | sim | Local de partida. |
| `destination` | VARCHAR(255) | sim | Destino. |
| `departure_at` | TIMESTAMPTZ | sim | Ida prevista (data e hora). |
| `return_at` | TIMESTAMPTZ | sim | Volta prevista. Precisa ser depois da ida (`ck_fleet_trips_period`). |
| `driver_id` | UUID → `fleet_drivers` | sim | Motorista escalado. |
| `vehicle_id` | UUID → `fleet_vehicles` | sim | Veículo escalado. |
| `actual_departure_at` | TIMESTAMPTZ | não | Saída real, registrada ao iniciar. |
| `actual_return_at` | TIMESTAMPTZ | não | Volta real, registrada ao concluir. |
| `start_odometer_km` | INTEGER | não | Quilometragem na saída. |
| `end_odometer_km` | INTEGER | não | Quilometragem na volta (≥ inicial, `ck_fleet_trips_odometer`). |
| `completion_notes` | TEXT | não | Observações da conclusão. |
| `cancellation_reason` | TEXT | não | Motivo do cancelamento. |
| `cancelled_at` | TIMESTAMPTZ | não | Quando foi cancelada. |
| `cancelled_by` | UUID → `users` | não | Quem cancelou. |
| `created_by` | UUID → `users` | não | Quem cadastrou. |
| `created_at` / `updated_at` | TIMESTAMPTZ | não | Criação e última alteração. |

Derivado: **distância** (`distanceKm` na API) = `end_odometer_km` − `start_odometer_km`. Conflito de agenda: duas viagens não canceladas do mesmo motorista ou do mesmo veículo não podem se sobrepor no intervalo previsto `[departure_at, return_at)` (uma pode começar exatamente quando a outra termina).

### `fleet_trip_participants` — participantes da viagem

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `trip_id` | UUID → `fleet_trips` | sim | Viagem (apagado em cascata com a viagem). |
| `participant_type` | VARCHAR(20) | sim | Tipo (`ParticipantType`). |
| `user_id` | UUID → `users` | não | Usuário do sistema, quando `USER`. |
| `client_id` | UUID → `clients` | não | Atendida, quando `CLIENT`. |
| `name` | VARCHAR(255) | sim | Nome no momento do cadastro (do usuário, da atendida ou informado). Permanece se o usuário ou a atendida for excluído. |
| `phone` | VARCHAR(50) | não | Telefone. |
| `document` | VARCHAR(50) | não | Documento (ex.: CPF/RG), útil para externos. |
| `notes` | TEXT | não | Observações (ex.: "acompanhante"). |

**Sigilo:** participantes `CLIENT` (atendidas) só aparecem com nome, telefone, documento e observações para quem pode ler a coluna `nome` na categoria de clientes; para os demais vêm com `hidden: true` e esses campos nulos. Incluir uma atendida também exige essa permissão.

---

## Tabelas do módulo de emendas

Acesso pela categoria nativa com `table_reference = 'amendments'`. Cada emenda é uma linha da planilha de emendas parlamentares (LOA, ciclos da SEPLAG). As colunas de status da planilha são **texto livre** e entram como vieram; a situação usada nos filtros é `amendments.status`, controlada pelo sistema.

**Escopo por setor:** a técnica vinculada a um setor (`amendment_sector_members`) só vê e altera as emendas do próprio setor e as que estão sob sua responsabilidade (`responsible_user_id`). Administradores e usuários sem setor (coordenação) veem todas, conforme a permissão na categoria.

Relações:

```
users 1─1 amendment_sector_members N─1 amendment_sectors
amendment_sectors 1─N amendments 1─N amendment_pendencies
                          │                 │
                          1─N amendment_activities (pendency_id opcional)
```

### `amendment_sectors` — setores responsáveis

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `name` | VARCHAR(255) | sim | Nome do setor, único sem diferenciar maiúsculas (`uq_amendment_sectors_name`). |
| `description` | TEXT | não | Descrição. |
| `is_active` | BOOLEAN | sim | Setor inativo não recebe novas emendas. Padrão `true`. |
| `created_at` / `updated_at` | TIMESTAMPTZ | não | Criação e última alteração. |

### `amendment_sector_members` — técnicas de cada setor

Cada usuário pertence a **no máximo um** setor. Vincular a outro setor move a técnica.

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `sector_id` | UUID → `amendment_sectors` | sim | Setor (vínculo apagado em cascata com o setor). Índice `idx_amendment_sector_members_sector`. |
| `user_id` | UUID → `users` | sim | Técnica, **única** na tabela (vínculo apagado em cascata com o usuário). |
| `created_by` | UUID → `users` | não | Quem fez o vínculo. |
| `created_at` | TIMESTAMPTZ | não | Quando foi vinculada. |

### `amendments` — emendas

A coluna **Planilha** indica o cabeçalho correspondente na planilha de emendas.

| Coluna | Tipo | Obrig. | Planilha | Descrição |
|---|---|---|---|---|
| `id` | UUID | sim | — | Identificador. |
| `exercise_year` | INTEGER | sim | LOA | Ano da Lei Orçamentária Anual (ex.: `2026`). |
| `cycle` | VARCHAR(50) | não | CICLO | Ciclo da SEPLAG (ex.: `4º CICLO`). |
| `parliamentarian` | VARCHAR(255) | sim | PARLAMENTAR | Parlamentar autor da emenda. |
| `category` | VARCHAR(100) | não | CATEGORIA | Categoria da emenda. |
| `alepe_code` | VARCHAR(50) | não | COD ALEPE | Código da emenda na ALEPE. |
| `code` | VARCHAR(50) | não | COD | Código da emenda. Único no ano sem diferenciar maiúsculas (`uq_amendments_year_code`); é a chave da importação da planilha. |
| `action_code` | VARCHAR(50) | não | AÇÃO_COD | Código da ação orçamentária. |
| `action_name` | VARCHAR(255) | não | AÇÃO_NOME | Nome da ação orçamentária. |
| `sub_action` | VARCHAR(255) | não | SUBAÇÃO | Subação. |
| `expense_group` | VARCHAR(20) | não | GD | Grupo de despesa. |
| `application_modality` | VARCHAR(20) | não | MOD | Modalidade de aplicação. |
| `beneficiary` | VARCHAR(255) | não | BENEFICIÁRIO | Entidade beneficiária. |
| `municipality` | VARCHAR(150) | não | MUNICÍPIO | Município. |
| `object` | TEXT | não | OBJETO | Objeto da emenda. |
| `type` | VARCHAR(100) | não | TIPO | Tipo. |
| `under_change` | VARCHAR(255) | não | EM ALTERAÇÃO | Indicação de alteração em andamento (texto livre). |
| `current_amount` | NUMERIC(15,2) | não | VALOR ATUAL | Valor atual (≥ 0). |
| `financial_status` | VARCHAR(255) | não | STATUS FINANCEIRO | Status financeiro (texto livre). |
| `seplag_impediment` | TEXT | não | IMPEDIMENTO TÉCNICO - SEPLAG | Impedimento técnico apontado pela SEPLAG (texto da planilha; os impedimentos acompanhados ficam em `amendment_pendencies`). |
| `documental_status` | VARCHAR(255) | não | STATUS DOCUMENTAL/ FÍSICO | Status documental/físico (texto livre). |
| `details` | TEXT | não | DETALHAMENTO | Detalhamento. |
| `notes` | TEXT | não | OBSERVAÇÕES | Observações. |
| `technical_area` | VARCHAR(255) | não | ÁREA TÉCNICA | Área técnica como veio da planilha. |
| `sector_id` | UUID → `amendment_sectors` | não | — | Setor responsável. |
| `responsible_user_id` | UUID → `users` | não | TÉCNICA RESPONSÁVEL | Técnica responsável, quando é usuária do sistema. |
| `responsible_name` | VARCHAR(255) | não | TÉCNICA RESPONSÁVEL | Nome da técnica responsável (também para quem não tem login). |
| `sei_number` | VARCHAR(50) | não | Nº SEI | Número do processo no SEI. |
| `technical_opinion` | TEXT | não | PARECER TÉCNICO | Parecer técnico. |
| `term_number` | VARCHAR(50) | não | Nº TERMO FOMENTO (TF) | Número do Termo de Fomento. |
| `term_end_date` | DATE | não | VIGÊNCIA (TF) | Fim da vigência do Termo de Fomento: **prazo limite para concluir a emenda**. Base do filtro "próximas da vigência". |
| `pf_number` | VARCHAR(50) | não | PF Nº | Número da Programação Financeira. |
| `pf_date` | DATE | não | DATA PF | Data da Programação Financeira. |
| `sefaz_pf` | VARCHAR(100) | não | SEFAZ_PF (DT./ AUT.) | Data/autorização da PF na SEFAZ. |
| `commitment_number` | VARCHAR(50) | não | Nº EMPENHO | Número do empenho. |
| `dh_number` | VARCHAR(50) | não | DH | Documento hábil. |
| `le_number` | VARCHAR(50) | não | LE | Número da LE. |
| `pd` | VARCHAR(100) | não | PD (Nº/ DT) | Programação de desembolso (número/data). |
| `ob_number` | VARCHAR(50) | não | Nº OB | Ordem bancária. |
| `payment_date` | DATE | não | DATA PAGTO | Data do pagamento. |
| `call_number` | VARCHAR(50) | não | Nº CHAMAMENTO (DP) | Número do chamamento público (sistema GTV). |
| `proposal_number` | VARCHAR(50) | não | Nº PROPOSTA | Número da proposta (sistema GTV). |
| `situation` | VARCHAR(255) | não | SITUAÇÃO | Situação como veio da planilha (texto livre). |
| `status` | VARCHAR(20) | sim | — | Situação controlada pelo sistema (`AmendmentStatus`). Padrão `IN_PROGRESS`. |
| `last_activity_at` | TIMESTAMPTZ | sim | — | Momento da última atividade registrada. Base do filtro "parada há mais tempo". |
| `completed_at` / `completed_by` | TIMESTAMPTZ / UUID → `users` | não | — | Quando e por quem foi concluída. |
| `cancelled_at` / `cancelled_by` | TIMESTAMPTZ / UUID → `users` | não | — | Quando e por quem foi cancelada. |
| `created_by` | UUID → `users` | não | — | Quem cadastrou. |
| `created_at` / `updated_at` | TIMESTAMPTZ | não | — | Criação e última alteração. |

Índices: `status`, `term_end_date`, `last_activity_at`, `responsible_user_id`, `sector_id`.

**Regras da situação (`status`):** impedimento aberto → `BLOCKED`; senão, espera aberta → `WAITING`; senão → `IN_PROGRESS`. `COMPLETED` e `CANCELLED` só por ação manual; concluir exige que não haja pendência aberta.

### `amendment_pendencies` — pendências (impedimentos e esperas)

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `amendment_id` | UUID → `amendments` | sim | Emenda (apagado em cascata com a emenda). |
| `kind` | VARCHAR(20) | sim | Tipo (`PendencyKind`). |
| `description` | TEXT | sim | O que impede ou o que está sendo aguardado. |
| `waiting_on` | VARCHAR(255) | não | De quem ou de quê a emenda depende (ex.: `SEPLAG`, `Beneficiário`). |
| `opened_at` | TIMESTAMPTZ | sim | Quando a pendência foi aberta. A mais antiga entre as abertas dá o "pendente há mais tempo". |
| `opened_by` | UUID → `users` | não | Quem abriu. |
| `resolved_at` | TIMESTAMPTZ | não | Quando foi resolvida (≥ `opened_at`, `ck_amendment_pendencies_resolution`). Nulo = **aberta**. |
| `resolved_by` | UUID → `users` | não | Quem resolveu. |
| `resolution` | TEXT | não | Como foi resolvida. |

Índice parcial `idx_amendment_pendencies_open` (só as abertas).

### `amendment_activities` — linha do tempo da emenda (imutável)

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `amendment_id` | UUID → `amendments` | sim | Emenda (apagado em cascata com a emenda). |
| `kind` | VARCHAR(30) | sim | Tipo do registro (`AmendmentActivityKind`). |
| `description` | TEXT | não | Texto livre do registro. |
| `changes` | JSONB | não | Campos alterados, no formato do core: `{"campo": {"antigo": "...", "novo": "..."}}`. |
| `pendency_id` | UUID → `amendment_pendencies` | não | Pendência aberta ou resolvida por este registro. |
| `user_id` | UUID → `users` | não | Quem registrou. |
| `occurred_at` | TIMESTAMPTZ | sim | Quando a atividade aconteceu (pode ser anterior ao registro). |
| `created_at` | TIMESTAMPTZ | não | Momento do registro. |

---

## Tabelas do módulo de tarefas

Acesso pela categoria nativa com `table_reference = 'tasks'`. Trilha de metas: cada **meta** reúne **tarefas**, e cada tarefa pode ter **subtarefas** (um nível só: subtarefa não tem subtarefa). Tarefas e subtarefas ficam na mesma tabela; a subtarefa tem `parent_id`. O acompanhamento segue o modelo das emendas: pendências, status controlado pelo sistema e histórico imutável.

**Responsáveis:** quem tem leitura na categoria também acompanha (anota, abre e resolve pendências, inicia, pausa, retoma, conclui, reabre, cria subtarefas) a tarefa de que é responsável e as subtarefas dela, e todas as tarefas da meta de que é dono (`owner_user_id`). O dono também altera os dados da própria meta. Para o resto, vale a permissão na categoria.

Relações:

```
task_goals 1─N tasks 1─N tasks (subtarefas, parent_id)
    │            │
    │            1─N task_pendencies
    │            │         │
    1─N task_activities (task_id e pendency_id opcionais)
```

### `task_goals` — metas (trilhas)

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `title` | VARCHAR(255) | sim | Título da meta. |
| `description` | TEXT | não | Descrição. |
| `owner_user_id` | UUID → `users` | não | Responsável pela meta: altera a meta e acompanha todas as tarefas dela. |
| `start_date` | DATE | não | Início previsto. |
| `due_date` | DATE | não | Prazo da meta (≥ `start_date`, `ck_task_goals_period`). Limita o prazo das tarefas e subtarefas dela. |
| `status` | VARCHAR(20) | sim | Situação (`TaskGoalStatus`). Padrão `ACTIVE`. |
| `hold_reason` | TEXT | não | Motivo da pausa, enquanto `ON_HOLD`. |
| `on_hold_since` | TIMESTAMPTZ | não | Desde quando está pausada. |
| `last_activity_at` | TIMESTAMPTZ | sim | Última atividade da meta ou de qualquer tarefa dela. |
| `completed_at` / `completed_by` | TIMESTAMPTZ / UUID → `users` | não | Quando e por quem foi concluída. |
| `cancelled_at` / `cancelled_by` | TIMESTAMPTZ / UUID → `users` | não | Quando e por quem foi cancelada. |
| `created_by` | UUID → `users` | não | Quem cadastrou. |
| `created_at` / `updated_at` | TIMESTAMPTZ | não | Criação e última alteração. |

Índices: `status`, `due_date`, `owner_user_id`.

**Progresso** (calculado, não gravado): tarefas concluídas ÷ tarefas não canceladas. Subtarefas não entram na conta da meta, só na da tarefa-mãe.

### `tasks` — tarefas e subtarefas

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `goal_id` | UUID → `task_goals` | sim | Meta (apagada em cascata com a meta). Subtarefa fica na mesma meta da tarefa-mãe. |
| `parent_id` | UUID → `tasks` | não | Tarefa-mãe. Nulo = **tarefa**; preenchido = **subtarefa** (apagada em cascata com a mãe; não pode apontar para si mesma, `ck_tasks_parent`). |
| `title` | VARCHAR(255) | sim | Título. |
| `description` | TEXT | não | Descrição. |
| `priority` | VARCHAR(10) | sim | Prioridade (`TaskPriority`). Padrão `MEDIUM`. |
| `start_date` | DATE | não | Início previsto. |
| `due_date` | DATE | não | Prazo (≥ `start_date`, `ck_tasks_period`). |
| `status` | VARCHAR(20) | sim | Situação controlada pelo sistema (`TaskStatus`). Padrão `TODO`. |
| `responsible_user_id` | UUID → `users` | não | Usuário do sistema responsável pela tarefa. É o que dá as permissões de responsável e o que o filtro `mine` usa. |
| `responsible_name` | VARCHAR(255) | não | Responsável em texto livre, que pode não ser usuário do sistema. Sem texto informado, guarda o nome do usuário vinculado. É o nome exibido e o que vai para o histórico. |
| `position` | INTEGER | sim | Ordem dentro da meta (tarefas) ou da tarefa-mãe (subtarefas). Padrão `0`. |
| `started_at` | TIMESTAMPTZ | não | Quando foi iniciada. |
| `hold_reason` | TEXT | não | Motivo da pausa, enquanto `ON_HOLD`. |
| `on_hold_since` | TIMESTAMPTZ | não | Desde quando está pausada. |
| `last_activity_at` | TIMESTAMPTZ | sim | Última atividade registrada. Base do indicador "parada". |
| `completed_at` / `completed_by` | TIMESTAMPTZ / UUID → `users` | não | Quando e por quem foi concluída. |
| `cancelled_at` / `cancelled_by` | TIMESTAMPTZ / UUID → `users` | não | Quando e por quem foi cancelada. |
| `created_by` | UUID → `users` | não | Quem cadastrou. |
| `created_at` / `updated_at` | TIMESTAMPTZ | não | Criação e última alteração. |

Índices: (`goal_id`, `position`), (`parent_id`, `position`), `status`, `due_date`, `responsible_user_id`, `last_activity_at`.

**Regras da situação (`status`)**, por precedência: `COMPLETED`/`CANCELLED` (manuais) → `ON_HOLD` (manual, com motivo) → impedimento aberto `BLOCKED` → espera aberta `WAITING` → `IN_PROGRESS` se `started_at` preenchido → `TODO`.

**Regras:**
- subtarefa não pode ter subtarefa e fica na mesma meta da tarefa-mãe (422);
- o prazo da tarefa ou subtarefa não pode passar do prazo da meta, e o prazo da meta não pode ficar antes do prazo de uma tarefa ou subtarefa aberta (422);
- o prazo da subtarefa não pode passar do prazo da tarefa-mãe, e o prazo da tarefa não pode ficar antes do prazo de uma subtarefa aberta (422);
- nas duas regras de prazo, sem prazo de um dos lados não há limite, e tarefas e subtarefas concluídas ou canceladas não contam;
- não se cria tarefa em meta concluída ou cancelada, nem subtarefa em tarefa fechada (422);
- iniciar uma subtarefa inicia junto a tarefa-mãe que ainda não foi iniciada;
- concluir a tarefa exige zero pendências abertas e todas as subtarefas fechadas (422); concluir tira a pausa;
- concluir a meta exige todas as tarefas e subtarefas fechadas (422);
- cancelar a tarefa encerra as pendências abertas e cancela as subtarefas abertas; cancelar a meta cancela todas as tarefas e subtarefas abertas;
- reabrir só vale para tarefa ou meta concluída ou cancelada; tarefa só reabre com a meta aberta, e subtarefa só com a tarefa-mãe aberta (422). Reabrir a meta não reabre as tarefas;
- meta ou tarefa fechada não é editada, não recebe pendência nem pausa (422); anotação é sempre permitida;
- pausar a meta não pausa as tarefas (é uma marcação da meta);
- toda ação atualiza `last_activity_at` da tarefa, da tarefa-mãe e da meta (nunca para trás);
- **parada**: aberta e sem atividade há pelo menos `app.tasks.idle-days` dias (padrão 7);
- **prazo** (`DeadlineStatus`): sem prazo, em dia, perto do prazo (até `app.tasks.deadline-alert-days` dias, padrão 3), atrasada ou fechada.

### `task_pendencies` — pendências (impedimentos e esperas)

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `task_id` | UUID → `tasks` | sim | Tarefa ou subtarefa (apagado em cascata com ela). |
| `kind` | VARCHAR(20) | sim | Tipo (`TaskPendencyKind`). |
| `description` | TEXT | sim | O que impede ou o que está sendo aguardado. |
| `waiting_on` | VARCHAR(255) | não | De quem ou de quê a tarefa depende (ex.: `Jurídico`, `Fornecedor`). |
| `opened_at` | TIMESTAMPTZ | sim | Quando a pendência foi aberta. |
| `opened_by` | UUID → `users` | não | Quem abriu. |
| `resolved_at` | TIMESTAMPTZ | não | Quando foi resolvida (≥ `opened_at`, `ck_task_pendencies_resolution`). Nulo = **aberta**. |
| `resolved_by` | UUID → `users` | não | Quem resolveu. |
| `resolution` | TEXT | não | Como foi resolvida. |

Índice parcial `idx_task_pendencies_open` (só as abertas).

### `task_activities` — histórico de atividades (imutável)

O histórico da meta junta os eventos dela e de todas as suas tarefas (`goal_id` sempre preenchido); o histórico de uma tarefa junta os eventos dela e das subtarefas.

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `goal_id` | UUID → `task_goals` | sim | Meta (apagado em cascata com a meta). |
| `task_id` | UUID → `tasks` | não | Tarefa ou subtarefa. Nulo = evento da própria meta. |
| `kind` | VARCHAR(30) | sim | Tipo do registro (`TaskActivityKind`). |
| `description` | TEXT | não | Texto livre do registro (ex.: anotação, motivo da pausa). |
| `changes` | JSONB | não | Campos alterados, no formato do core: `{"campo": {"antigo": "...", "novo": "..."}}`. |
| `pendency_id` | UUID → `task_pendencies` | não | Pendência aberta ou resolvida por este registro. |
| `user_id` | UUID → `users` | não | Quem registrou. |
| `occurred_at` | TIMESTAMPTZ | sim | Quando a atividade aconteceu (pode ser anterior ao registro). |
| `created_at` | TIMESTAMPTZ | não | Momento do registro. |

Índices: (`goal_id`, `occurred_at`), (`task_id`, `occurred_at`), `user_id`.

---

## Tabelas do módulo de recursos humanos

Acesso pela categoria nativa com `table_reference = 'hr_interns'`.

### `hr_interns` — estagiários

| Coluna | Tipo | Obrig. | Descrição |
|---|---|---|---|
| `id` | UUID | sim | Identificador. |
| `name` | VARCHAR(255) | sim | Nome do estagiário. |
| `cpf` | VARCHAR(11) | sim | CPF, só dígitos e com dígitos verificadores válidos; único. |
| `birth_date` | DATE | não | Data de nascimento. |
| `email` | VARCHAR(255) | não | E-mail. |
| `phone` | VARCHAR(50) | não | Telefone. |
| `institution` | VARCHAR(255) | sim | Instituição de ensino. |
| `course` | VARCHAR(255) | sim | Curso. |
| `course_period` | VARCHAR(50) | não | Período ou semestre (ex.: "5º período"). |
| `integration_agency` | VARCHAR(255) | não | Agente de integração (ex.: CIEE), se houver. |
| `department` | VARCHAR(255) | não | Setor de lotação. |
| `supervisor_name` | VARCHAR(255) | não | Supervisor do estágio. |
| `weekly_hours` | INTEGER | não | Carga horária semanal, de 1 a 40. |
| `stipend` | NUMERIC(12,2) | não | Bolsa mensal (≥ 0). |
| `contract_start` | DATE | sim | Início da vigência. |
| `contract_end` | DATE | sim | Fim da vigência (≥ início). Prorrogar = alterar esta data. |
| `terminated_on` | DATE | não | Desligamento antes do fim da vigência (≥ início). |
| `termination_reason` | TEXT | não | Motivo do desligamento (só com `terminated_on`). |
| `notes` | TEXT | não | Observações. |
| `created_by` | UUID → `users` | não | Quem cadastrou. |
| `created_at` / `updated_at` | TIMESTAMPTZ | não | Criação e última alteração. |

Índices: `contract_end`, `lower(name)`.

---

## Valores de domínio (enums)

### Core

| Enum | Valores | Onde |
|---|---|---|
| `ActivityType` | `MANUAL` (registro manual com tipo configurável), `CREATED`, `UPDATED`, `DELETED`, `FILE_UPLOADED`, `FILE_UPDATED`, `FILE_REMOVED`, `FILE_DOWNLOADED` | `activities_ledger.action_type` |
| `ConfidentialityLevel` | `INTERNAL` (interno) < `RESTRICTED` (restrito) < `CONFIDENTIAL` (sigiloso) | `files.confidentiality_level`, `permissions.max_confidentiality` |
| `FieldType` | `TEXT`, `NUMBER`, `DATE`, `BOOLEAN`, `LIST` | `category_fields.field_type` |
| `RecordType` | `CLIENT` (`/clients`, tabela `clients`), `DYNAMIC_ENTITY` (`/dynamic-entities`, tabela `dynamic_entities`) | Rotas de registro e polimorfismo |
| `FilterOperator` | `EQUALS`, `NOT_EQUALS`, `CONTAINS`, `STARTS_WITH`, `IN`, `GT`, `GTE`, `LT`, `LTE`, `BETWEEN`, `IS_EMPTY`, `NOT_EMPTY` | `POST /dynamic-entities/search` |

### Financeiro

| Enum | Valor | Significado |
|---|---|---|
| `FinanceOperationMethod` | `OPENING` | Valor inicial informado ao criar a ação; entra como saldo a distribuir. |
| | `DISTRIBUTION` | Reparte o saldo a distribuir da ação entre as subações dela. |
| | `TRANSFER_BETWEEN_SUB_ACTIONS` | **Método A**: move disponível entre subações da mesma ação. |
| | `TRANSFER_BETWEEN_ACTIONS` | **Método B**: move disponível para a subação de outra ação (os totais das duas ações mudam). |
| | `TAC` | **Método C**: soma valor à ação; o não alocado fica a distribuir. |
| | `COMMITMENT` | Empenho. |
| | `COMMITMENT_CANCELLATION` | Anulação (parcial ou total) da parte não liquidada de um empenho. |
| | `LIQUIDATION` | Liquidação de um empenho. |
| | `PAYMENT` | Pagamento de um empenho (até o liquidado). |
| `FinanceEntryKind` | `BUDGET` | Dotação: valor total da ação (sem subação) ou dotação da subação. |
| | `COMMITTED` | Empenhado da subação (anulação lança negativo). |
| | `LIQUIDATED` | Liquidado da subação. |
| | `PAID` | Pago da subação. |
| `CommitmentStatus` (derivado) | `TO_LIQUIDATE` | Há valor a liquidar. |
| | `TO_PAY` | Tudo liquidado, há valor a pagar. |
| | `PAID` | Tudo liquidado e pago. |
| | `CANCELLED` | Anulado por inteiro, sem nada liquidado. |

### Frotas

| Enum | Valor | Significado |
|---|---|---|
| `TripStatus` | `SCHEDULED` | Agendada. Única situação em que a viagem pode ser editada, iniciada ou cancelada. |
| | `IN_PROGRESS` | Em andamento (iniciada, com saída real e km inicial). |
| | `COMPLETED` | Concluída (com volta real e km final). |
| | `CANCELLED` | Cancelada (com motivo). Não ocupa mais a agenda. |
| `ParticipantType` | `USER` | Usuário do sistema (servidora). |
| | `CLIENT` | Atendida cadastrada em `clients` (dado sensível). |
| | `EXTERNAL` | Pessoa sem cadastro: nome (obrigatório), telefone e documento. |

### Emendas

| Enum | Valor | Significado |
|---|---|---|
| `AmendmentStatus` | `IN_PROGRESS` | Em andamento: sem pendência aberta. |
| | `WAITING` | Aguardando: há espera aberta e nenhum impedimento aberto. |
| | `BLOCKED` | Com impedimento: há impedimento aberto. |
| | `COMPLETED` | Concluída (manual, sem pendências abertas). |
| | `CANCELLED` | Cancelada (manual). |
| `PendencyKind` | `IMPEDIMENT` | Impedimento: algo impede o andamento (ex.: impedimento técnico da SEPLAG). |
| | `WAITING` | Espera: a emenda aguarda algo ou alguém (ex.: documento do beneficiário). |
| `AmendmentActivityKind` | `CREATED` | Cadastro da emenda. |
| | `FIELD_UPDATE` | Alteração de campos (com `changes`). |
| | `NOTE` | Anotação livre da técnica. |
| | `PENDENCY_OPENED` | Abertura de impedimento ou espera. |
| | `PENDENCY_RESOLVED` | Resolução de uma pendência. |
| | `COMPLETED` | Conclusão. |
| | `REOPENED` | Reabertura de emenda concluída ou cancelada. |
| | `CANCELLED` | Cancelamento. |
| | `IMPORTED` | Criação ou atualização pela importação da planilha. |
| `DeadlineStatus` (derivado) | `NO_TERM` | Sem data de vigência. |
| | `OK` | Dentro do prazo, fora da janela de alerta. |
| | `NEAR` | Vigência termina em até `app.amendments.deadline-alert-days` dias (padrão 30). |
| | `EXPIRED` | Vigência já passou e a emenda não foi concluída. |
| | `CLOSED` | Emenda concluída ou cancelada: o prazo não se aplica mais. |
| `AmendmentSort` (listagem) | `RECENT` | Última atividade mais recente primeiro (padrão). |
| | `IDLE` | Parada há mais tempo primeiro. |
| | `DEADLINE` | Vigência mais próxima primeiro (sem vigência no fim). |
| | `OLDEST_PENDENCY` | Pendência aberta mais antiga primeiro (sem pendência no fim). |
| | `AMOUNT` | Maior valor atual primeiro. |
| | `PARLIAMENTARIAN` | Parlamentar em ordem alfabética. |

### Recursos humanos

| Enum | Valor | Significado |
|---|---|---|
| `ContractStatus` | `UPCOMING` | A iniciar: a vigência começa depois de hoje. |
| | `ACTIVE` | Vigente: faltam mais de 30 dias para o fim. |
| | `EXPIRING` | Vencendo: faltam até 30 dias para o fim. |
| | `EXPIRED` | Vencido: o fim já passou, sem desligamento. |
| | `TERMINATED` | Encerrado: desligamento registrado com data até hoje. |

### Tarefas

| Enum | Valor | Significado |
|---|---|---|
| `TaskGoalStatus` | `ACTIVE` | Em andamento. |
| | `ON_HOLD` | Pausada (manual, com motivo). |
| | `COMPLETED` | Concluída (manual, com todas as tarefas fechadas). |
| | `CANCELLED` | Cancelada (manual). |
| `TaskStatus` | `TODO` | A fazer: ainda não iniciada, sem pausa nem pendência aberta. |
| | `IN_PROGRESS` | Em andamento: iniciada, sem pausa nem pendência aberta. |
| | `WAITING` | Aguardando: há espera aberta e nenhum impedimento aberto. |
| | `BLOCKED` | Com impedimento: há impedimento aberto. |
| | `ON_HOLD` | Pausada (manual, com motivo); vale mais que as pendências. |
| | `COMPLETED` | Concluída (manual, sem pendências abertas e com as subtarefas fechadas). |
| | `CANCELLED` | Cancelada (manual). |
| `TaskPriority` | `LOW` | Baixa. |
| | `MEDIUM` | Média (padrão). |
| | `HIGH` | Alta. |
| | `URGENT` | Urgente. |
| `TaskPendencyKind` | `IMPEDIMENT` | Impedimento: algo impede o andamento. |
| | `WAITING` | Espera: a tarefa aguarda algo ou alguém. |
| `TaskActivityKind` | `CREATED` | Cadastro da meta, tarefa ou subtarefa. |
| | `FIELD_UPDATE` | Alteração de campos (com `changes`). |
| | `NOTE` | Anotação livre. |
| | `STARTED` | Início da tarefa. |
| | `PENDENCY_OPENED` | Abertura de impedimento ou espera. |
| | `PENDENCY_RESOLVED` | Resolução de uma pendência. |
| | `PUT_ON_HOLD` | Pausa (com o motivo em `description`). |
| | `RESUMED` | Retomada após pausa. |
| | `COMPLETED` | Conclusão. |
| | `REOPENED` | Reabertura de meta ou tarefa concluída ou cancelada. |
| | `CANCELLED` | Cancelamento. |
| `DeadlineStatus` (tarefas, derivado) | `NO_DUE` | Sem prazo. |
| | `OK` | Dentro do prazo, fora da janela de alerta. |
| | `NEAR` | Prazo em até `app.tasks.deadline-alert-days` dias (padrão 3). |
| | `OVERDUE` | Prazo já passou e não foi concluída. |
| | `CLOSED` | Concluída ou cancelada: o prazo não se aplica mais. |
| `TaskLevel` (listagem) | `ALL` | Tarefas e subtarefas (padrão). |
| | `ROOT` | Só tarefas. |
| | `SUBTASK` | Só subtarefas. |
| `TaskSort` (listagem) | `RECENT` | Última atividade mais recente primeiro (padrão). |
| | `IDLE` | Parada há mais tempo primeiro. |
| | `DUE_DATE` | Prazo mais próximo primeiro (sem prazo no fim). |
| | `PRIORITY` | Mais urgente primeiro, depois prazo. |
| | `POSITION` | Por meta, tarefas antes das subtarefas, na ordem definida (`position`). |
| | `OLDEST_PENDENCY` | Pendência aberta mais antiga primeiro (sem pendência no fim). |
| `GoalSort` (listagem) | `RECENT` | Última atividade mais recente primeiro (padrão). |
| | `IDLE` | Parada há mais tempo primeiro. |
| | `DUE_DATE` | Prazo mais próximo primeiro (sem prazo no fim). |
| | `TITLE` | Título em ordem alfabética. |

---

## Rotas da API

Acesso: **público**, **autenticado**, **admin** (administrador global), ou a permissão na categoria (**leitura**, **criação**, **edição**, **exclusão**). No financeiro, a categoria é a nativa com `table_reference = 'finance_actions'`.

### Autenticação e usuários

| Método | Rota | Acesso | Descrição |
|---|---|---|---|
| `POST` | `/auth/login` | público | Login com e-mail e senha; devolve o JWT. |
| `GET` | `/auth/me` | autenticado | Usuário logado e acesso efetivo por categoria. |
| `PUT` | `/auth/me/password` | autenticado | Troca a própria senha. |
| `GET` | `/users` | admin | Lista usuários. |
| `GET` | `/users/{id}` | admin ou o próprio | Busca usuário. |
| `GET` | `/users/{id}/activities` | admin ou o próprio | Ações realizadas pelo usuário (auditoria). |
| `POST` | `/users` | admin | Cria usuário. |
| `PUT` | `/users/{id}` | admin | Atualiza usuário. |
| `DELETE` | `/users/{id}` | admin | Exclui usuário. |

### Categorias, campos, tipos de registro e permissões

| Método | Rota | Acesso | Descrição |
|---|---|---|---|
| `GET` | `/categories` | autenticado | Lista categorias (usuário comum vê só as que pode ler). |
| `GET` | `/categories/{id}` | leitura | Busca categoria. |
| `POST` | `/categories` | admin | Cria categoria (com os tipos de registro padrão). |
| `PUT` | `/categories/{id}` | admin | Atualiza categoria. |
| `DELETE` | `/categories/{id}` | admin | Exclui categoria (409 se houver registros ou tipos já usados). |
| `GET` | `/categories/{categoryId}/fields` | leitura | Lista campos da categoria dinâmica. |
| `POST` | `/categories/{categoryId}/fields` | admin | Cria campo. |
| `PUT` | `/categories/{categoryId}/fields/{fieldId}` | admin | Atualiza campo. |
| `DELETE` | `/categories/{categoryId}/fields/{fieldId}?purgeData=false` | admin | Remove campo (opcionalmente apaga os valores). |
| `GET` | `/categories/{categoryId}/activity-types?includeInactive=false` | leitura | Lista tipos de registro manual. |
| `POST` | `/categories/{categoryId}/activity-types` | admin | Cria tipo. |
| `PUT` | `/categories/{categoryId}/activity-types/{typeId}` | admin | Atualiza tipo. |
| `DELETE` | `/categories/{categoryId}/activity-types/{typeId}` | admin | Exclui tipo. |
| `GET` | `/permissions?userId=` | admin | Lista permissões. |
| `GET` | `/permissions/{id}` | admin | Busca permissão. |
| `POST` | `/permissions` | admin | Cria permissão. |
| `PUT` | `/permissions/{id}` | admin | Atualiza permissão. |
| `DELETE` | `/permissions/{id}` | admin | Remove permissão. |

### Clientes, entidades dinâmicas, linha do tempo e documentos

| Método | Rota | Acesso | Descrição |
|---|---|---|---|
| `GET` | `/clients` | leitura | Lista clientes. |
| `GET` | `/clients/{id}` | leitura | Busca cliente. |
| `POST` | `/clients` | criação | Cria cliente. |
| `PUT` | `/clients/{id}` | edição | Atualiza cliente. |
| `DELETE` | `/clients/{id}` | exclusão | Exclui cliente e documentos (histórico permanece). |
| `GET` | `/dynamic-entities?categoryId=` | leitura | Lista registros dinâmicos. |
| `GET` | `/dynamic-entities/{id}` | leitura | Busca registro. |
| `POST` | `/dynamic-entities/search` | leitura | Busca com filtros (`FilterOperator`). |
| `POST` | `/dynamic-entities` | criação | Cria registro. |
| `PUT` | `/dynamic-entities/{id}` | edição | Atualiza registro. |
| `DELETE` | `/dynamic-entities/{id}` | exclusão | Exclui registro e documentos (histórico permanece). |
| `GET` | `/{tipo}/{id}/overview` | leitura | Visão 360°: registro + linha do tempo + documentos. `{tipo}` = `clients` ou `dynamic-entities`. |
| `GET` | `/{tipo}/{id}/activities` | leitura | Linha do tempo do registro. |
| `POST` | `/{tipo}/{id}/activities` | edição | Registra atendimento manual. |
| `GET` | `/{tipo}/{id}/files` | leitura | Documentos do registro (só sigilo permitido). |
| `POST` | `/{tipo}/{id}/files` | edição | Envia documento (`multipart/form-data`). |
| `GET` | `/files/{id}` | leitura + sigilo | Metadados do documento. |
| `GET` | `/files/{id}/download` | leitura + sigilo | Baixa o arquivo. |
| `PATCH` | `/files/{id}` | edição + sigilo | Altera o nível de sigilo. |
| `DELETE` | `/files/{id}` | exclusão + sigilo | Remove o documento. |

### Financeiro

Em todas as rotas `?date=AAAA-MM-DD` mostra os valores no fim daquele dia (pela data real das operações). Em todas as operações, o corpo aceita `date` opcional (data real; padrão hoje; nunca futura).

| Método | Rota | Acesso | Descrição |
|---|---|---|---|
| `GET` | `/finance/dashboard?date=` | leitura | Todas as ações com subações e totais gerais (total, distribuído, a distribuir, empenhado, liquidado, pago, disponível). |
| `GET` | `/finance/actions?date=` | leitura | Lista de ações (mesmo conteúdo do dashboard, sem totais gerais). |
| `GET` | `/finance/actions/{id}?date=` | leitura | Uma ação com subações. |
| `GET` | `/finance/actions/{id}/history?from=&to=` | leitura | Operações da ação (mais recente primeiro) com variação e valor acumulado de total, a distribuir, empenhado, liquidado, pago e disponível. |
| `POST` | `/finance/actions` | criação | Cria ação: `code`, `name`, `description`, `initialAmount`, `initialDate`. |
| `PUT` | `/finance/actions/{id}` | edição | Altera `code`, `name`, `description`, `isActive`. |
| `DELETE` | `/finance/actions/{id}` | exclusão | Exclui ação sem movimentação (409 caso contrário). |
| `POST` | `/finance/actions/{id}/sub-actions` | criação | Cria subação (dotação zero): `code`, `name`, `description`. |
| `GET` | `/finance/sub-actions/{id}?date=` | leitura | Uma subação. |
| `GET` | `/finance/sub-actions/{id}/history?from=&to=` | leitura | Operações da subação com variação e acumulado de dotação, empenhado, liquidado, pago e disponível. |
| `PUT` | `/finance/sub-actions/{id}` | edição | Altera `code`, `name`, `description`, `isActive`. |
| `DELETE` | `/finance/sub-actions/{id}` | exclusão | Exclui subação sem movimentação (409 caso contrário). |
| `GET` | `/finance/operations?actionId=&subActionId=&commitmentId=&method=&from=&to=` | leitura | Histórico geral de operações (filtros pela data real). |
| `GET` | `/finance/operations/{id}` | leitura | Uma operação com lançamentos. |
| `POST` | `/finance/operations/distributions` | edição | Distribuição: `actionId`, `allocations[]`, `description`, `date`. |
| `POST` | `/finance/operations/sub-action-transfers` | edição | Método A: `fromSubActionId`, `toSubActionId`, `amount`, `description`, `date`. |
| `POST` | `/finance/operations/action-transfers` | edição | Método B: mesmos campos do Método A. |
| `POST` | `/finance/operations/tac` | edição | Método C: `actionId`, `amount`, `allocations[]` (opcional), `description`, `date`. |
| `GET` | `/finance/commitments?actionId=&subActionId=&creditor=&status=` | leitura | Lista empenhos (mais recentes primeiro pela data do empenho). |
| `GET` | `/finance/commitments/{id}` | leitura | Empenho com todas as suas operações. |
| `POST` | `/finance/commitments` | edição | Empenha: `subActionId`, `number`, `creditor`, `description`, `amount`, `date`. |
| `PUT` | `/finance/commitments/{id}` | edição | Altera `number`, `creditor`, `description`. |
| `POST` | `/finance/commitments/{id}/liquidations` | edição | Liquida: `amount`, `description`, `date`. |
| `POST` | `/finance/commitments/{id}/payments` | edição | Paga: `amount`, `description`, `date`. |
| `POST` | `/finance/commitments/{id}/cancellations` | edição | Anula a parte não liquidada: `amount`, `description`, `date`. |

**Campos de resposta do financeiro:** `totalAmount`, `distributedAmount`, `undistributedAmount`, `balance` (dotação da subação), `committedAmount`, `liquidatedAmount`, `paidAmount`, `availableAmount`; nas operações, `number`, `method`, `methodLabel`, `operationDate` (data real), `registeredAt` (registro), `commitmentId`/`commitmentNumber` e `entries[]` (`kind`, `amount` com sinal); nos empenhos, `commitmentDate`, `cancelledAmount`, `toLiquidateAmount`, `toPayAmount`, `status`.

### Frotas

Acesso pela categoria nativa com `table_reference = 'fleet_trips'`. Datas e horas no formato `AAAA-MM-DDTHH:MM[:SS]`.

| Método | Rota | Acesso | Descrição |
|---|---|---|---|
| `GET` | `/fleet/drivers` | leitura | Lista motoristas (com `licenseExpired`). |
| `GET` | `/fleet/drivers/{id}` | leitura | Busca motorista. |
| `POST` | `/fleet/drivers` | criação | Cria: `name`, `phone`, `licenseNumber`, `licenseCategory`, `licenseExpiry`, `userId`, `notes`. |
| `PUT` | `/fleet/drivers/{id}` | edição | Altera os mesmos campos e `isActive`. |
| `DELETE` | `/fleet/drivers/{id}` | exclusão | Exclui motorista sem viagens (409 caso contrário). |
| `GET` | `/fleet/vehicles` | leitura | Lista veículos. |
| `GET` | `/fleet/vehicles/{id}` | leitura | Busca veículo. |
| `POST` | `/fleet/vehicles` | criação | Cria: `plate`, `brand`, `model`, `year`, `color`, `capacity`, `odometerKm`, `notes`. |
| `PUT` | `/fleet/vehicles/{id}` | edição | Altera os mesmos campos e `isActive`. |
| `DELETE` | `/fleet/vehicles/{id}` | exclusão | Exclui veículo sem viagens (409 caso contrário). |
| `GET` | `/fleet/trips?from=&to=&driverId=&vehicleId=&status=` | leitura | Agenda: viagens que se sobrepõem ao período (datas `AAAA-MM-DD`), em ordem de saída. |
| `GET` | `/fleet/trips/mine?from=&to=` | autenticado | Agenda do motorista vinculado ao usuário logado (404 se não houver vínculo). Não exige permissão na categoria. |
| `GET` | `/fleet/trips/{id}` | leitura ou o motorista da viagem | Uma viagem com participantes. |
| `POST` | `/fleet/trips` | criação | Agenda: `driverId`, `vehicleId`, `purpose`, `description`, `departureLocation`, `destination`, `departureAt`, `returnAt`, `participants[]` (`type`, `userId`, `clientId`, `name`, `phone`, `document`, `notes`). |
| `PUT` | `/fleet/trips/{id}` | edição | Altera viagem agendada (mesmos campos; `participants` substitui a lista). |
| `POST` | `/fleet/trips/{id}/start` | edição | Inicia: `startOdometerKm`, `actualDepartureAt` (padrão agora). |
| `POST` | `/fleet/trips/{id}/complete` | edição | Conclui: `endOdometerKm`, `actualReturnAt` (padrão agora), `notes`. Avança o odômetro do veículo. |
| `POST` | `/fleet/trips/{id}/cancel` | edição | Cancela viagem agendada: `reason` (obrigatório). |
| `GET` | `/fleet/availability?start=&end=` | leitura | Motoristas (ativos, sem viagem no intervalo e com CNH válida até o fim) e veículos (ativos e livres) disponíveis. |

**Regras de escala** (criação e edição, com motorista e veículo travados durante a checagem): volta depois da ida (400); motorista e veículo ativos (422); CNH válida até o dia da volta (422); sem sobreposição com outra viagem não cancelada do motorista ou do veículo (409, informando a viagem em conflito); participantes ≤ `capacity` (422); sem participante repetido (400).

**Campos de resposta da viagem:** `number`, `status`, `statusLabel`, `driver` (`id`, `name`, `phone`), `vehicle` (`id`, `plate`, `brand`, `model`, `capacity`), `participantCount`, `participants[]` (com `hidden`), `actualDepartureAt`, `actualReturnAt`, `startOdometerKm`, `endOdometerKm`, `distanceKm`, `completionNotes`, `cancellationReason`, `cancelledAt`, `cancelledBy`.


### Emendas

Acesso pela categoria nativa com `table_reference = 'amendments'`. Datas `AAAA-MM-DD`; datas e horas `AAAA-MM-DDTHH:MM[:SS]`.

| Método | Rota | Acesso | Descrição |
|---|---|---|---|
| `GET` | `/amendments/sectors` | leitura | Lista setores. |
| `GET` | `/amendments/sectors/{id}` | leitura | Busca setor. |
| `POST` | `/amendments/sectors` | criação | Cria: `name`, `description`. |
| `PUT` | `/amendments/sectors/{id}` | edição | Altera os mesmos campos e `isActive`. |
| `DELETE` | `/amendments/sectors/{id}` | exclusão | Exclui setor sem emendas (409 caso contrário). Os vínculos das técnicas caem junto. |
| `GET` | `/amendments/sectors/{id}/members` | leitura | Técnicas do setor: `userId`, `name`, `email`, `isActive`, `createdAt`. |
| `PUT` | `/amendments/sectors/{id}/members/{userId}` | coordenação | Vincula a técnica ao setor; se já estava em outro, passa para este. Responde com a técnica. |
| `DELETE` | `/amendments/sectors/{id}/members/{userId}` | coordenação | Desvincula a técnica (404 se ela não for deste setor). |
| `GET` | `/amendments/access` | autenticado | Permissões do usuário logado no módulo: `canRead`, `canCreate`, `canUpdate`, `canDelete`, `restrictedToSector`, `sector` (`id`, `name`; nulo se não restrito) e `canManageSectorMembers`. |
| `GET` | `/amendments` | leitura | Lista emendas com filtros (abaixo) e `sort` (`AmendmentSort`). |
| `GET` | `/amendments/summary?exerciseYear=&sectorId=&responsibleUserId=&mine=&idleDays=` | leitura | Contadores: `total`, `byStatus`, `open`, `pending`, `expired`, `nearDeadline` (com `deadlineAlertDays`) e `idle` (paradas há `idleDays` dias ou mais, padrão 30). |
| `GET` | `/amendments/options` | leitura | Valores já usados, para os filtros: `exerciseYears`, `cycles`, `parliamentarians`, `municipalities`, `categories`, `types`, `technicalAreas`. |
| `GET` | `/amendments/{id}` | leitura | Uma emenda. |
| `POST` | `/amendments` | criação | Cadastra com todos os campos da planilha (ver `amendments`; nomes em camelCase, ex.: `termEndDate`), `sectorId` e `responsibleUserId`. Obrigatórios: `exerciseYear`, `parliamentarian`. |
| `PUT` | `/amendments/{id}` | edição | Substitui os campos (campo ausente = vazio) e aceita `comment` para a linha do tempo. Registra `FIELD_UPDATE` com os campos que mudaram. |
| `DELETE` | `/amendments/{id}` | exclusão | Exclui a emenda com pendências e linha do tempo. |
| `GET` | `/amendments/{id}/timeline` | leitura | Linha do tempo (mais recente primeiro). |
| `GET` | `/amendments/{id}/pendencies?open=` | leitura | Pendências (`open=true` só abertas, `false` só resolvidas). |
| `POST` | `/amendments/{id}/notes` | edição | Anotação: `description`, `occurredAt` (padrão agora). |
| `POST` | `/amendments/{id}/pendencies` | edição | Abre pendência: `kind` (`IMPEDIMENT`/`WAITING`), `description`, `waitingOn`, `openedAt`. |
| `POST` | `/amendments/{id}/pendencies/{pendencyId}/resolve` | edição | Resolve: `resolution` (obrigatório), `resolvedAt`. |
| `POST` | `/amendments/{id}/complete` | edição | Conclui: `description`, `completedAt`. |
| `POST` | `/amendments/{id}/cancel` | edição | Cancela: `reason` (obrigatório). |
| `POST` | `/amendments/{id}/reopen` | edição | Reabre concluída ou cancelada: `reason` (obrigatório). |

**Filtros de `GET /amendments`** (todos opcionais, combinados com "e"): `status` (um ou vários: `?status=WAITING&status=BLOCKED`), `open` (não concluída nem cancelada), `pending` (com pendência aberta), `pendencyKind` (com pendência aberta daquele tipo), `idleDays` (parada há N dias ou mais), `deadlineWithinDays` (vigência entre hoje e hoje + N), `expired` (vigência vencida), `sectorId`, `responsibleUserId`, `mine` (técnica responsável = usuário logado), `exerciseYear`, `cycle` (igual, sem diferenciar maiúsculas), `parliamentarian` e `municipality` (contém), `q` (contém, em parlamentar, beneficiário, município, objeto, códigos, Nº SEI, Nº TF, técnica e nome da ação). `idleDays`, `deadlineWithinDays` e `expired` só trazem emendas abertas.

**Acesso "coordenação":** permissão de edição na categoria e não estar vinculado a um setor (administradores sempre podem).

**Escopo por setor:** a técnica com setor só alcança as emendas do próprio setor e as que estão sob sua responsabilidade. Listagem, painel (`summary`) e valores dos filtros (`options`) já vêm filtrados; ler, alterar, registrar atividade ou excluir uma emenda fora do escopo dá 403. Ao cadastrar sem `sectorId`, a emenda vai para o setor da técnica; colocar a emenda em outro setor (no cadastro ou na alteração) dá 403. A técnica responsável (`responsibleUserId`), se tiver setor, precisa ser do setor da emenda (422).

**Regras:** código único no ano (409); setor atribuído precisa estar ativo (422); emenda concluída ou cancelada não é editada nem recebe pendência (422, reabra antes), mas aceita anotação; concluir exige zero pendências abertas (422); cancelar encerra as pendências abertas; datas informadas (`occurredAt`, `openedAt`, `resolvedAt`, `completedAt`) não podem ser no futuro (400) e a resolução não pode ser antes da abertura (422). Toda atividade avança `last_activity_at` (nunca para trás) e as mudanças de situação entram em `changes.status`.

**Campos de resposta da emenda:** todos os campos da planilha, `sector` (`id`, `name`), `responsibleUser` (`id`, `name`), `status`, `statusLabel`, `lastActivityAt`, `idleDays` (dias desde a última atividade), `daysToDeadline` (negativo = vencida), `deadlineStatus`, `openPendencies`, `oldestOpenPendencyAt`, `completedAt`/`completedBy`, `cancelledAt`/`cancelledBy`. **Pendência:** `kind`, `kindLabel`, `description`, `waitingOn`, `open`, `openedAt`/`openedBy`, `resolvedAt`/`resolvedBy`, `resolution`, `daysOpen`. **Atividade:** `kind`, `kindLabel`, `description`, `changes`, `pendencyId`, `user`, `occurredAt`, `createdAt`.

### Tarefas

Acesso pela categoria nativa com `table_reference = 'tasks'`. Datas `AAAA-MM-DD`; datas e horas `AAAA-MM-DDTHH:MM[:SS]`. Na coluna Acesso, **gestor da meta** = edição na categoria ou dono da meta; **responsável** = edição na categoria, ou leitura + responsável pela tarefa, pela tarefa-mãe ou dono da meta.

| Método | Rota | Acesso | Descrição |
|---|---|---|---|
| `GET` | `/tasks/access` | autenticado | Permissões do usuário logado na categoria: `canRead`, `canCreate`, `canUpdate`, `canDelete`. |
| `GET` | `/tasks/goals` | leitura | Lista metas com filtros (abaixo) e `sort` (`GoalSort`). |
| `GET` | `/tasks/goals/{id}` | leitura | Meta (`goal`) com as tarefas na ordem definida (`tasks`), cada uma com `subtasks`. |
| `GET` | `/tasks/goals/{id}/timeline` | leitura | Histórico da meta e de todas as tarefas dela (mais recente primeiro). |
| `POST` | `/tasks/goals` | criação | Cadastra: `title` (obrigatório), `description`, `ownerUserId`, `startDate`, `dueDate`. |
| `PUT` | `/tasks/goals/{id}` | gestor da meta | Substitui os mesmos campos (ausente = vazio) e aceita `comment`. Registra `FIELD_UPDATE` com o que mudou. |
| `DELETE` | `/tasks/goals/{id}` | exclusão | Exclui a meta com tarefas, subtarefas, pendências e histórico. |
| `POST` | `/tasks/goals/{id}/notes` | gestor da meta | Anotação: `description`, `occurredAt` (padrão agora). |
| `POST` | `/tasks/goals/{id}/hold` | gestor da meta | Pausa meta em andamento: `reason` (obrigatório). |
| `POST` | `/tasks/goals/{id}/resume` | gestor da meta | Retoma meta pausada: `description` (opcional; corpo opcional). |
| `POST` | `/tasks/goals/{id}/complete` | gestor da meta | Conclui (todas as tarefas fechadas): `description`, `completedAt` (corpo opcional). |
| `POST` | `/tasks/goals/{id}/cancel` | gestor da meta | Cancela a meta e as tarefas abertas: `reason` (obrigatório). |
| `POST` | `/tasks/goals/{id}/reopen` | gestor da meta | Reabre meta concluída ou cancelada: `reason` (obrigatório). |
| `GET` | `/tasks` | leitura | Lista tarefas e subtarefas com filtros (abaixo) e `sort` (`TaskSort`). Sem `subtasks` na resposta. |
| `GET` | `/tasks/summary?goalId=&responsibleUserId=&responsibleName=&mine=` | leitura | Contadores (tarefas e subtarefas): `total`, `byStatus`, `open`, `pending`, `overdue`, `nearDue` (com `deadlineAlertDays`) e `idle` (com `idleDays`). |
| `GET` | `/tasks/options?goalId=` | leitura | Valores já usados, para montar os filtros: `goals` (`id`, `title`, `status`, em ordem alfabética), `responsibleUsers` (`id`, `name`; com `goalId`, só os responsáveis das tarefas daquela meta), `responsibleNames` (nomes de responsável em texto livre já usados, em ordem alfabética; com `goalId`, só os daquela meta; servem de sugestão ao atribuir) e `goalOwners` (`id`, `name`). |
| `GET` | `/tasks/{id}` | leitura | Uma tarefa com as `subtasks`. |
| `GET` | `/tasks/{id}/timeline` | leitura | Histórico da tarefa e das subtarefas (mais recente primeiro). |
| `GET` | `/tasks/{id}/pendencies?open=` | leitura | Pendências (`open=true` só abertas, `false` só resolvidas). |
| `POST` | `/tasks` | criação, ou dono da meta; subtarefa: criação, ou responsável pela tarefa-mãe ou dono da meta | Cadastra: `goalId` (obrigatório para tarefa), `parentId` (subtarefa), `title` (obrigatório), `description`, `priority` (padrão `MEDIUM`), `startDate`, `dueDate`, `responsibleUserId`, `responsibleName`, `position` (padrão: no fim). |
| `PUT` | `/tasks/{id}` | responsável | Substitui `title`, `description`, `startDate`, `dueDate`, `responsibleUserId`, `responsibleName` (ausente = vazio); `priority` e `position` ausentes mantêm os atuais; `goalId` e `parentId` são ignorados. Aceita `comment`. |
| `DELETE` | `/tasks/{id}` | exclusão | Exclui a tarefa com subtarefas, pendências e histórico dela. |
| `POST` | `/tasks/{id}/notes` | responsável | Anotação: `description`, `occurredAt`. |
| `POST` | `/tasks/{id}/start` | responsável | Inicia: `description`, `startedAt` (corpo opcional). Subtarefa inicia junto a tarefa-mãe não iniciada. |
| `POST` | `/tasks/{id}/pendencies` | responsável | Abre pendência: `kind` (`IMPEDIMENT`/`WAITING`), `description`, `waitingOn`, `openedAt`. |
| `POST` | `/tasks/{id}/pendencies/{pendencyId}/resolve` | responsável | Resolve: `resolution` (obrigatório), `resolvedAt`. |
| `POST` | `/tasks/{id}/hold` | responsável | Pausa: `reason` (obrigatório). |
| `POST` | `/tasks/{id}/resume` | responsável | Retoma: `description` (opcional; corpo opcional). |
| `POST` | `/tasks/{id}/complete` | responsável | Conclui: `description`, `completedAt` (corpo opcional). |
| `POST` | `/tasks/{id}/cancel` | responsável | Cancela a tarefa e as subtarefas abertas: `reason` (obrigatório). |
| `POST` | `/tasks/{id}/reopen` | responsável | Reabre concluída ou cancelada: `reason` (obrigatório). |

**Filtros de `GET /tasks/goals`** (opcionais, combinados com "e"): `status` (um ou vários), `open`, `ownerUserId`, `mine` (dono = usuário logado), `idleDays` (parada há N dias ou mais), `dueWithinDays` (prazo entre hoje e hoje + N), `overdue` (atrasada), `q` (contém, em título e descrição).

**Filtros de `GET /tasks`** (opcionais, combinados com "e"): `goalId`, `parentId` (subtarefas de uma tarefa), `level` (`TaskLevel`), `status` e `priority` (um ou vários), `open`, `pending` (aguardando ou com impedimento), `pendencyKind` (com pendência aberta daquele tipo), `responsibleUserId`, `responsibleName` (igual, sem diferenciar maiúsculas), `mine` (responsável = usuário logado), `idleDays`, `dueWithinDays`, `overdue`, `q` (contém, em título, descrição e nome do responsável). `idleDays`, `dueWithinDays` e `overdue` só trazem tarefas/metas abertas.

**Sem escopo por usuário:** diferente de emendas, o módulo não tem setores. Quem tem leitura vê todas as metas e tarefas, então listagem, painel e `options` não são recortados por usuário; o recorte das opções é pela meta (`goalId`).

**Validações:** prazo antes do início (400); prazo da tarefa ou subtarefa depois do prazo da meta, ou prazo da meta antes do de uma tarefa ou subtarefa aberta (422); prazo da subtarefa depois do prazo da tarefa-mãe, ou prazo da tarefa antes do de uma subtarefa aberta (422); datas informadas (`occurredAt`, `startedAt`, `openedAt`, `resolvedAt`, `completedAt`) não podem ser no futuro (400); resolução antes da abertura (422); responsável novo (`responsibleUserId`) precisa ser usuário ativo (422). `responsibleName` é livre, com até 255 caracteres. As mudanças de status entram em `changes.status` no histórico.

**Campos de resposta da meta:** `id`, `title`, `description`, `owner` (`id`, `name`), `startDate`, `dueDate`, `status`, `statusLabel`, `holdReason`, `onHoldSince`, `lastActivityAt`, `idleDays`, `idle` (parada), `daysToDue` (negativo = atrasada), `deadlineStatus`, `progress` (`total`, `completed`, `cancelled`, `percent` das tarefas; `percent` nulo sem tarefas a contar), `completedAt`/`completedBy`, `cancelledAt`/`cancelledBy`, `createdBy`, `createdAt`, `updatedAt`.

**Campos de resposta da tarefa:** `id`, `goal` (`id`, `title`, `status`), `parent` (`id`, `title`, `status`; nulo em tarefa), `subtask`, `title`, `description`, `priority`, `priorityLabel`, `startDate`, `dueDate`, `status`, `statusLabel`, `responsibleUser`, `responsibleName`, `position`, `startedAt`, `holdReason`, `onHoldSince`, `lastActivityAt`, `idleDays`, `idle`, `daysToDue`, `deadlineStatus`, `openPendencies`, `oldestOpenPendencyAt`, `progress` (das subtarefas; nulo em subtarefa), `completedAt`/`completedBy`, `cancelledAt`/`cancelledBy`, `createdBy`, `createdAt`, `updatedAt`, `subtasks` (só no detalhe). **Pendência:** `taskId`, `kind`, `kindLabel`, `description`, `waitingOn`, `open`, `openedAt`/`openedBy`, `resolvedAt`/`resolvedBy`, `resolution`, `daysOpen`. **Atividade:** `goalId`, `task` (`id`, `title`, `status`; nulo = evento da meta), `subtask`, `kind`, `kindLabel`, `description`, `changes`, `pendencyId`, `user`, `occurredAt`, `createdAt`.


### Recursos humanos

Acesso pela categoria nativa com `table_reference = 'hr_interns'`. Datas `AAAA-MM-DD`.

| Método | Rota | Acesso | Descrição |
|---|---|---|---|
| `GET` | `/hr/interns` | leitura | Lista todos os estagiários em ordem de nome. |
| `GET` | `/hr/interns/{id}` | leitura | Ficha do estagiário. |
| `POST` | `/hr/interns` | criação | Cadastra (**201**). CPF repetido: **409**. |
| `PUT` | `/hr/interns/{id}` | edição | Altera tudo, inclusive a vigência e o desligamento. |
| `DELETE` | `/hr/interns/{id}` | exclusão | Exclui o cadastro (**204**). |

**Corpo (`POST`/`PUT`):** `name`*, `cpf`* (11 dígitos), `birthDate`, `email`, `phone`, `institution`*, `course`*, `coursePeriod`, `integrationAgency`, `department`, `supervisorName`, `weeklyHours` (1–40), `stipend`, `contractStart`*, `contractEnd`*, `terminatedOn`, `terminationReason`, `notes`. Erros de validação vêm em `errors` por campo (**400**).

**Campos de resposta:** os do corpo, mais `id`, `contractStatus`, `contractStatusLabel`, `daysRemaining` (dias até o fim; negativo = vencido; nulo quando encerrado), `createdBy`, `createdAt`, `updatedAt`.

---

## Glossário

| Termo | Significado |
|---|---|
| Categoria nativa | Categoria cujos registros vivem em tabela própria com regras fixas (`clients`, `finance_actions`). |
| Categoria dinâmica | Categoria cujos campos são definidos em `category_fields` e os registros vivem em `dynamic_entities`. |
| Linha do tempo | Histórico imutável de um registro (`activities_ledger`). |
| Sigilo | Nível de confidencialidade de um documento (`ConfidentialityLevel`). |
| Ação | Unidade orçamentária com valor total, repartido entre subações. |
| Subação | Fatia de uma ação, com dotação própria e execução da despesa. |
| Dotação | Valor destinado à subação (`balance`); muda por distribuição, TAC e transferências. |
| Saldo a distribuir | Parte do valor total da ação ainda não repartida entre as subações. |
| Disponível | O que ainda pode ser empenhado ou transferido: dotação − empenhado (na ação: total − empenhado). |
| TAC | Termo aditivo: acréscimo de valor a uma ação (Método C). |
| Empenho | Reserva de parte do disponível para um favorecido; primeira etapa da despesa. |
| Anulação de empenho | Cancelamento da parte ainda não liquidada; o valor volta a ficar disponível. |
| Liquidação | Reconhecimento de que a despesa empenhada é devida (ex.: entrega conferida). |
| Pagamento | Saída do dinheiro; só até o valor liquidado. |
| Data real | Data em que a operação de fato aconteceu (`operation_date`), diferente do momento do registro. |
| Escala | Designação de um motorista e um veículo para uma viagem em um intervalo de tempo. |
| Agenda do motorista | Viagens de um motorista em um período; o próprio motorista a vê em `/fleet/trips/mine`. |
| Conflito de agenda | Duas viagens não canceladas do mesmo motorista ou veículo com horários sobrepostos (recusado). |
| Capacidade | Lugares para passageiros do veículo, sem o motorista; limita os participantes. |
| Odômetro | Quilometragem do veículo; avança com a km final das viagens concluídas. |
| Linha do tempo financeira | Toda operação com data passada é conferida dia a dia: disponível da subação, saldo a distribuir da ação e ordem empenho → liquidação → pagamento nunca podem ficar inválidos em nenhum dia. |
| Emenda parlamentar | Recurso do orçamento indicado por um parlamentar para um beneficiário e objeto específicos. |
| LOA | Lei Orçamentária Anual; `exercise_year` é o ano dela. |
| Ciclo | Rodada de atualização das emendas pela SEPLAG (ex.: 4º ciclo). |
| ALEPE | Assembleia Legislativa de Pernambuco; origem do `alepe_code`. |
| SEPLAG | Secretaria de Planejamento e Gestão; organiza os ciclos e aponta impedimentos técnicos. |
| GD / MOD | Grupo de despesa / modalidade de aplicação da classificação orçamentária. |
| SEI | Sistema Eletrônico de Informações; `sei_number` é o processo. |
| Termo de Fomento (TF) | Instrumento firmado com o beneficiário; sua **vigência** (`term_end_date`) é o prazo limite para concluir a emenda. |
| PF | Programação Financeira (autorizada pela SEFAZ). |
| DH / LE / PD / OB | Documento hábil / LE / programação de desembolso / ordem bancária: etapas da execução financeira até o pagamento. |
| GTV | Sistema de Gestão de Transferência Voluntária (chamamento e proposta). |
| Pendência | Impedimento ou espera aberta em uma emenda; enquanto houver, a emenda não pode ser concluída. |
| Parada há mais tempo | Emenda cuja última atividade (`last_activity_at`) é a mais antiga. |
| Técnica de emendas | Usuária vinculada a um setor de emendas (`amendment_sector_members`); trabalha só nas emendas do seu setor e nas que estão sob sua responsabilidade. |
| Coordenação (emendas) | Quem tem edição na categoria "Emendas" e não está vinculado a um setor: vê todas as emendas e vincula as técnicas aos setores. |
| Meta (trilha) | Objetivo que reúne tarefas (`task_goals`), com dono, prazo e progresso calculado. |
| Tarefa | Item de trabalho de uma meta (`tasks` sem `parent_id`), com prazo, prioridade e responsável. |
| Subtarefa | Parte de uma tarefa (`tasks` com `parent_id`); um nível só. A tarefa só é concluída com todas as subtarefas fechadas. |
| Pendência (tarefas) | Impedimento ou espera aberta em uma tarefa; enquanto houver, a tarefa não pode ser concluída. |
| Pausada | Meta ou tarefa suspensa de propósito (`ON_HOLD`), com motivo; diferente de "parada". |
| Parada (tarefas) | Meta ou tarefa aberta sem nenhuma atividade há N dias (calculado por `last_activity_at`; padrão `app.tasks.idle-days` = 7). |
| Dono da meta | Usuário em `task_goals.owner_user_id`: altera a meta e acompanha todas as tarefas dela, mesmo só com leitura na categoria. |
| Vigência (estágio) | Período do termo de compromisso de estágio (`contract_start` a `contract_end`). Prorrogar é alterar a data de fim. |
| Desligamento | Fim do estágio antes do fim da vigência (`terminated_on`); o contrato passa a "encerrado". |
