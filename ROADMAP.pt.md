[English](ROADMAP.md) | **Português**

# ROADMAP: Rise, app de treino (Android, offline-first, Kotlin + Rust)

## Como usar este ficheiro

- Marca `[x]` só quando o passo funciona **e consegues explicá-lo por palavras tuas**.
- Segue as fases por ordem. Cada uma acaba com algo que funciona.
- O código Rust e Kotlin é escrito por ti. Usa a IA para explicar conceitos e erros e para rever, não para gerar a solução.
- Quando bloqueares: lê o erro todo, tenta durante 20–30 minutos e depois pede uma pista.
- Não há prazos. Faz um passo pequeno de cada vez.
- Aprende cada conceito quando o projeto precisar dele. Os cursos da JetBrains são opcionais, para o tempo livre.

## Regras do projeto

- Os dados vivem no telemóvel, sem servidor nem contas. De preferência, tudo funciona no dispositivo.
- A Internet só entra quando uma funcionalidade precisar mesmo dela (atualizações, partilha), e a app tem de continuar a funcionar sem rede.
- Só treino. Nada de finanças ou hábitos.
- Compose desenha, o ViewModel gere o estado do ecrã, o Rust trata das regras e dos dados.
- O Kotlin não escreve SQL.
- O Rust não sabe nada sobre ecrãs.

## Arquitetura

```
Compose (ecrãs)
   ↓ eventos        ↑ estado (StateFlow)
ViewModel
   ↓ chamadas fora da thread da UI (Dispatchers.IO)
Bindings Kotlin gerados pelo UniFFI
   ↓
Rust: regras de treino + rusqlite
   ↓
rise.db (armazenamento privado da app)
```

Estrutura do repo:

```
rise/
├── app/                     # Android (Kotlin + Compose)
├── rust/                    # crate rise-core
│   ├── Cargo.toml
│   ├── uniffi-bindgen.rs
│   ├── data/                # exercises.json
│   ├── migrations/
│   └── src/
├── build-rust.ps1
├── ROADMAP.md
├── ROADMAP.pt.md
└── README.md
```

Começa com um só crate. Separa em módulos (`model`, `db`, `rules`, `api`) quando o código o pedir.

---

## Fase 0: Ferramentas e repo

**Aprendes:** o que cada ferramenta faz e como se organiza o projeto.

- [x] Instalar o Android Studio
- [x] No SDK Manager > SDK Tools, instalar **NDK (Side by side)** e **Command-line Tools**
- [x] Instalar Rust com o [rustup](https://rustup.rs) (no Windows, aceitar as C++ Build Tools)
- [x] `rustup target add aarch64-linux-android x86_64-linux-android`
- [x] `cargo install cargo-ndk`
- [x] Ativar as opções de programador e a depuração USB no telemóvel
- [x] Android Studio > New Project > **Empty Activity** (a de Compose)
  - Name: `Rise`
  - Package: `dev.barrosw5.rise`
  - Build configuration: Kotlin DSL
- [x] Correr a app vazia no telemóvel
- [x] Na raiz do projeto: `cargo new --lib rust --name rise-core --vcs none`
- [x] Preparar o `.gitignore` da raiz:

```gitignore
# Android / Gradle
*.iml
.gradle
local.properties
build/
/captures
.externalNativeBuild
.cxx
.DS_Store

# Android Studio
/.idea/

# Rust and generated files
rust/target/
app/src/main/jniLibs/
app/src/main/java/uniffi/

# Signing keys (never commit these)
*.jks
*.keystore
```

- [x] Criar `README.md` (o que é, em 3 linhas)
- [x] Copiar o `ROADMAP.md` e o `ROADMAP.pt.md` para a raiz
- [x] Criar o repo local:

```powershell
git init -b main
git add .
git status          # check what is going in
git commit -m "chore: initial project"
```

- [x] Quando o quiseres no GitHub, criar um repo vazio e privado chamado `rise` e correr:

```powershell
git remote add origin https://github.com/barrosw5/rise.git
git push -u origin main
```

O `Cargo.lock` vai para o Git, porque isto é uma aplicação.

**Feito quando:** a app abre no telemóvel e o repo tem o primeiro commit.

---

## Fase 1: A ponte Kotlin ↔ Rust

**Objetivo:** carregar num botão na app e ver um texto criado em Rust.

**Como funciona:** o Rust é compilado para uma biblioteca (`.so`) que vai dentro da app. O **UniFFI** gera código Kotlin (os *bindings*) para chamares as funções dessa biblioteca como se fossem de Kotlin.

Referências para consulta: [guia do UniFFI](https://mozilla.github.io/uniffi-rs/) e [cargo-ndk](https://github.com/bbqsrc/cargo-ndk). Os comandos `cargo` desta fase correm **dentro de `rust/`**.

### 1.1 Adicionar o UniFFI

- [x] Correr `cargo add uniffi --features cli`

**O que é:** adiciona a biblioteca (*crate*) UniFFI às dependências do projeto Rust. `--features cli` ativa a parte de linha de comandos, de que o gerador precisa.
**Confirma:** o `rust/Cargo.toml` tem uma linha `uniffi` em `[dependencies]`.

### 1.2 Configurar o Cargo.toml

- [x] Acrescentar isto ao `rust/Cargo.toml`, sem apagar o resto:

```toml
[lib]
crate-type = ["lib", "cdylib"]

[[bin]]
name = "uniffi-bindgen"
path = "uniffi-bindgen.rs"
```

**O que é:** `cdylib` cria uma biblioteca que outras linguagens conseguem carregar; `lib` mantém-na utilizável por código Rust. O bloco `[[bin]]` declara um pequeno programa que vai gerar o Kotlin.
**Nota:** este programa só existe depois do passo 1.3, por isso o Cargo dá erro se compilares antes.

### 1.3 Criar o gerador

- [x] Criar `rust/uniffi-bindgen.rs` (ao lado do `Cargo.toml`, **não** dentro de `src/`)
- [x] Escrever uma função `main` que chama `uniffi::uniffi_bindgen_main()`

**O que é:** `main` é o ponto de entrada de um programa. Este usa o gerador que já vem no UniFFI. Em Rust, uma função declara-se com `fn nome() { }` e `::` acede a algo dentro de um módulo ou crate.

### 1.4 Ativar o UniFFI na biblioteca

- [x] Em `rust/src/lib.rs`, apagar o exemplo do `cargo new` (a função `add` e o teste)
- [x] No topo, escrever `uniffi::setup_scaffolding!();`

**O que é:** o `!` indica uma **macro**, código que gera código durante a compilação. Esta cria a base de que o UniFFI precisa.

### 1.5 Escrever a primeira função

- [x] Escrever uma função pública `greeting` que recebe `name: String` e devolve uma `String` com uma saudação
- [x] Pôr `#[uniffi::export]` na linha acima
- [x] Correr `cargo build`

**Pistas:** `pub fn` cria uma função pública; o tipo devolvido vem depois de `->`; a macro `format!` junta texto com variáveis; a última expressão, sem `;`, é o valor devolvido.
**O que é:** `#[uniffi::export]` diz ao UniFFI para disponibilizar a função ao Kotlin.

### 1.6 Compilar para Android

- [x] Correr:

```powershell
cargo ndk -t arm64-v8a -o ../app/src/main/jniLibs build --release
```

| Parte | O que faz |
|---|---|
| `cargo ndk` | compila com as ferramentas do NDK |
| `-t arm64-v8a` | escolhe Android ARM de 64 bits |
| `-o ../app/src/main/jniLibs` | copia a biblioteca para onde o Android a procura (`..` é a pasta acima) |
| `build --release` | compila uma versão otimizada |

**Confirma:** existe `app/src/main/jniLibs/arm64-v8a/librise_core.so`.
Para o emulador num PC Intel ou AMD, junta `-t x86_64`.

### 1.7 Gerar o código Kotlin

- [x] Correr, um de cada vez:

```powershell
cargo build --release
cargo run --features=uniffi/cli --bin uniffi-bindgen -- generate target/release/rise_core.dll --language kotlin --out-dir ../app/src/main/java
```

**O que é:** o primeiro compila a biblioteca para o Windows (`.dll`). O segundo corre o teu gerador, que lê da `.dll` a lista de funções exportadas e escreve o Kotlin. `--features=uniffi/cli` ativa a parte de linha de comandos; o que vem depois de `--` são argumentos para o gerador.
**Confirma:** apareceu um ficheiro `.kt` em `app/src/main/java/uniffi/rise_core/`. Não o edites: é gerado outra vez a cada execução.

### 1.8 Adicionar o JNA

- [x] No `app/build.gradle.kts` (o da pasta `app`), dentro de `dependencies { }`, acrescentar:

```kotlin
// Required by the Kotlin bindings generated by UniFFI
implementation("net.java.dev.jna:jna:5.17.0@aar")
```

- [x] Carregar em **Sync Now**

**O que é:** o JNA permite ao código gerado chamar a biblioteca nativa. `@aar` pede o pacote para Android. Se o Android Studio sugerir passar a dependência para o `libs.versions.toml`, podes ignorar por agora.

### 1.9 Chamar o Rust a partir de um botão

- [x] No `MainActivity.kt`, importar `uniffi.rise_core.greeting`
- [x] Criar um composable com um `Button` e um `Text`
- [x] Guardar o texto num estado
- [x] Ao carregar no botão, chamar `greeting` e atualizar o estado
- [x] Mostrar o composable no `setContent`, no lugar do `Greeting` de exemplo (apaga também o exemplo e o seu preview)

**O que é:** um **composable** é uma função que descreve parte do ecrã. Quando um estado que ele lê muda, o Compose volta a desenhar (*recomposição*).
**Pistas:** `var text by remember { mutableStateOf("") }`, `Column`, `Button(onClick = { })`. Mantém o `innerPadding` do `Scaffold`. Com `Alt+Enter` adicionas os imports em falta.
**Confirma:** carrega no ▶ e depois no botão; aparece a saudação do Rust.
Esta função é instantânea, por isso pode ser chamada no clique. As chamadas à base de dados vão sair da thread da UI.

### 1.10 Criar o script de build

- [x] Criar `build-rust.ps1` na raiz com:

```powershell
# Stop if a PowerShell command fails
$ErrorActionPreference = "Stop"

# Run from the rust folder, wherever the script is called from
Push-Location "$PSScriptRoot\rust"
try {
    # Build the library for the phone
    cargo ndk -t arm64-v8a -o ../app/src/main/jniLibs build --release
    if ($LASTEXITCODE -ne 0) { throw "Android build failed" }

    # Build the library for the PC (used to generate the bindings)
    cargo build --release
    if ($LASTEXITCODE -ne 0) { throw "Host build failed" }

    # Generate the Kotlin bindings
    cargo run --features=uniffi/cli --bin uniffi-bindgen -- generate target/release/rise_core.dll --language kotlin --out-dir ../app/src/main/java
    if ($LASTEXITCODE -ne 0) { throw "Binding generation failed" }
}
finally {
    Pop-Location
}
```

- [x] Correr `.\build-rust.ps1` na raiz

**O que é:** junta os passos 1.6 e 1.7 e para no primeiro erro. `$LASTEXITCODE` guarda o resultado do último programa; `0` significa sucesso.
Se o Windows bloquear scripts: `powershell -ExecutionPolicy Bypass -File .\build-rust.ps1`

### 1.11 Fechar o ciclo

- [x] Mudar a saudação no Rust, correr o script, carregar no ▶ e ver o texto novo no telemóvel
- [x] Fazer commit e push (confirmar no `git status` que o `Cargo.lock` entra e que `target/`, `jniLibs/` e `uniffi/` ficam de fora)

**Lembra-te:** quando mudares Rust, corre o script **antes** do ▶.

**Feito quando:** um texto criado em Rust aparece no teu telemóvel e sabes explicar o caminho do botão até ao Rust.

---

## Fase 2: Catálogo de exercícios

**Objetivo:** ver no telemóvel uma lista de exercícios reais, com pesquisa e filtros.

**Aprendes:** `struct`, `enum`, `serde`, iteradores, erros, testes e listas em Compose.

**Dados:** [free-exercise-db](https://github.com/yuhonas/free-exercise-db), com mais de 800 exercícios em JSON (licença Unlicense). O ficheiro é descarregado uma vez e vai dentro da app, que continua sem Internet.

**Limites conhecidos:** os textos estão em inglês; a calistenia tem de ser filtrada por `body only`; os dados não dizem como se regista cada exercício. As imagens ficam para depois, porque há uma [dúvida em aberto sobre direitos de autor](https://github.com/yuhonas/free-exercise-db/issues/13).

### 2.1 Obter os dados

- [x] Descarregar o `dist/exercises.json` para `rust/data/exercises.json`
- [x] Abrir o ficheiro e perceber que campos tem um exercício

### 2.2 O primeiro tipo

- [x] `cargo add serde --features derive` e `cargo add serde_json`
- [x] Criar a `struct Exercise` com todos os campos do JSON
- [x] Usar `Vec` nas listas e `Option` nos campos que podem ser `null`
- [x] Ligar os nomes *camelCase* do JSON aos *snake_case* do Rust com `#[serde(rename_all = "camelCase")]`

### 2.3 Ler o JSON

- [x] Meter o ficheiro dentro da biblioteca com `include_str!`
- [x] Converter o texto num `Vec<Exercise>`, devolvendo um `Result`
- [x] Escrever um teste que confirma que a lista não vem vazia

### 2.4 Passar a lista ao Kotlin

- [x] Exportar a `struct` com `uniffi::Record` e uma função que devolve a lista
- [x] Mostrar no telemóvel o número de exercícios

### 2.5 Mostrar a lista

- [x] Mostrar os nomes com uma `LazyColumn`

### 2.6 Mais detalhes

- [x] Trocar o texto do equipamento e dos músculos por `enum`
- [x] Mostrar o equipamento e os músculos principais em cada linha da lista

### 2.7 Pesquisar e filtrar

- [x] Filtrar em Rust por nome, músculo e equipamento (incluindo `body only`), com testes
- [x] Criar a caixa de pesquisa e os filtros no Compose

### 2.8 Tipo de registo

- [x] Criar um `enum`: peso + reps, só reps, tempo
- [x] Escrever com `match` a regra que escolhe o tipo de cada exercício, com testes
- [x] Anotar os exercícios em que a regra falha e decidir como os corrigir

### 2.9 Arrumar

- [x] Criar um tipo de erro próprio (`thiserror`) que chegue ao Kotlin, sem `unwrap()` no código da app
- [x] Separar o código em módulos, se o `lib.rs` já estiver confuso
- [x] `cargo fmt`, `cargo clippy` e `cargo test` sem problemas

**Feito quando:** procuras um exercício no telemóvel, vês os detalhes certos e as regras estão testadas no PC.

---

## Fase 2.5: Primeira release

**Objetivo:** instalar a app a partir de uma release do GitHub.

**Aprendes:** assinatura de apps, versões e releases.

- [x] Criar a chave de assinatura **fora do repo** e guardar uma cópia de segurança (ficheiro e palavra-passe)
- [x] Configurar a assinatura de release no Gradle, sem palavras-passe no Git
- [x] Definir `versionCode` e `versionName`
- [x] Criar o ícone da app
- [x] Gerar o APK de release e testá-lo no telemóvel
- [x] Publicar a primeira GitHub Release com o APK

**Feito quando:** a app assinada está numa release do GitHub e instala no telemóvel. As atualizações dentro da app ficam para a fase 6.5.

---

## Fase 3: Dados em SQLite

**Objetivo:** guardar perfis, exercícios, treinos e séries numa base de dados local que sobrevive ao fecho da app.

**Aprendes:** modelar com tipos em Rust, SQL, transações, migrações, `Mutex` entre threads e exposição via UniFFI.

> Os comandos `cargo` desta fase correm **dentro de `rust/`**. Sempre que alterares Rust, corre `.\build-rust.ps1` na raiz antes de testar no telemóvel.

### Modelo de dados

```text
user_profile (1 linha: sexo, ano nasc., altura, modo de peso em halteres)
body_weight_entry (histórico de peso corporal)

exercise (catálogo + personalizados)
   ▲                  ▲
   │                  │
template_exercise   workout_exercise ◄── workout (1 sessão)
   │                  ▲                      ▲
   ▼                  │                      │
template          set_entry              (template_id opcional)
```

| Tabela | Campos principais | Notas |
|---|---|---|
| `user_profile` | `id` (`1`), `sex` (opcional), `birth_year` (opcional), `height_cm` (opcional), `dumbbell_weight_mode` (`per_dumbbell` \| `total`), `updated_at` | Preferência de halteres vive aqui porque o Rust precisa dela para volume e PRs |
| `body_weight_entry` | `id`, `weight_grams`, `measured_at` | Pesos em gramas inteiras; datas em UTC (`i64`) |
| `exercise` | `id`, `name`, `category`, `equipment`, `force`, `level`, `mechanic`, `primary_muscles`, `secondary_muscles`, `log_type`, `is_custom` | Unifica `exercises.json` e exercícios criados por ti |
| `template` | `id`, `name`, `notes`, `created_at` | Rotina reutilizável (usada na Fase 5) |
| `template_exercise` | `id`, `template_id`, `exercise_id`, `position`, `target_sets`, `rest_seconds` | Ordem dos exercícios na rotina |
| `workout` | `id`, `template_id` (opcional), `name`, `started_at`, `finished_at` (opcional), `notes` | `finished_at IS NULL` indica treino ativo |
| `workout_exercise` | `id`, `workout_id`, `exercise_id`, `position`, `notes` | Exercícios feitos nesta sessão |
| `set_entry` | `id`, `workout_exercise_id`, `position`, `set_type` (`warmup` \| `normal`), `weight_grams`, `reps`, `duration_seconds`, `logged_at` | Mapeada no Rust para `enum SetValue` |

### 3.1 Tipos de domínio e validação em Rust

- [x] Criar os enums base do treino e perfil: `Sex` (`Male`, `Female`), `DumbbellWeightMode` (`PerDumbbell`, `Total`), `SetType` (`WarmUp`, `Normal`) e `SetValue` (`WeightReps`, `RepsOnly`, `Time`)
- [x] Definir as unidades no código: pesos em gramas inteiras (`i64` ou `u32`, ex.: `22,5 kg = 22500`) e datas em instantes UTC (`i64` epoch seconds)
- [x] Criar as structs de domínio: `UserProfile` (com `sex`, `birth_year` e `height_cm` opcionais), `BodyWeightEntry`, `Template`, `TemplateExercise`, `Workout`, `WorkoutExercise` e `SetEntry`
- [x] Escrever funções de validação (`reps > 0`, `weight_grams >= 0`, `duration_seconds > 0`, `birth_year` e `height_cm` razoáveis) com testes para casos válidos e inválidos

### 3.2 Ligar o SQLite (`rusqlite`)

- [x] Correr `cargo add rusqlite --features bundled`
- [x] Criar o módulo `db` em `rust/src/` e uma função auxiliar que abre uma base de dados em memória para testes
- [x] Ativar `PRAGMA foreign_keys = ON` sempre que uma ligação é aberta

### 3.3 Esquema SQL e primeira migração

- [x] Criar `rust/migrations/001_init.sql` com as 8 tabelas do modelo acima
- [x] Embutir o SQL com `include_str!` e controlar a versão da base de dados com `PRAGMA user_version`
- [x] Escrever um teste em memória que corre a migração duas vezes seguidas sem erro (idempotência) e confirma a `user_version`

### 3.4 Catálogo + exercícios personalizados na base de dados

- [x] Popular a tabela `exercise` a partir de `exercises.json` na inicialização (`INSERT OR IGNORE`), guardando também o `log_type` calculado (para poderes corrigir exceções)
- [x] Implementar funções para criar exercício personalizado e listar/pesquisar exercícios unificados (catálogo + personalizados), com testes

### 3.5 `RiseStore` seguro entre threads e erros para o Kotlin

- [x] Criar `RiseStore` com `Mutex<Connection>` e erro próprio (`thiserror` + `uniffi(flat_error)`), sem `unwrap()` no código da app
- [x] Exportar `RiseStore` via UniFFI (`uniffi::Object`) com construtor `open(path: String)`
- [x] No Kotlin, abrir a base de dados usando `context.getDatabasePath("rise.db")` e garantir que a pasta pai existe

### 3.6 Perfil do utilizador e peso corporal

- [x] Implementar guardar/ler `user_profile` (`sex`, `birth_year`, `height_cm` opcionais + `dumbbell_weight_mode`) com parâmetros SQL
- [x] Implementar registar/listar `body_weight_entry` (peso em gramas + instante UTC) com testes em memória

### 3.7 Ciclo completo do treino (gravação imediata)

- [x] Iniciar um treino (`workout`) e devolver o treino ativo (`finished_at IS NULL`) para poder ser retomado
- [x] Adicionar exercícios ao treino (`workout_exercise`) mantendo a ordem (`position`)
- [x] Gravar **cada série no momento** (`set_entry`), editar, apagar e terminar o treino (`finished_at`)
- [x] Usar sempre parâmetros nas queries (nunca concatenar texto) e testar o ciclo completo em memória

### 3.8 Persistência e arrumação

- [x] Escrever um teste de migração/reabertura que confirma que os dados gravados continuam lá depois de fechar e reabrir o `RiseStore`
- [x] Ligar um fluxo mínimo de teste no telemóvel (ex.: botão/ecrã temporário ou ecrã simples) para confirmar que gravar uma série, forçar o fecho da app e reabrir mantém os dados
- [x] `cargo fmt`, `cargo clippy` e `cargo test` sem avisos nem erros

**Feito quando:** gravas uma série, forças o fecho da app, reabres e ela está lá.

---

## Fase 4: Registar um treino (MVP)

**Aprendes:** ViewModel, `StateFlow`, coroutines, navegação e listas em Compose.

- [x] Criar um repositório Kotlin que é o único a chamar o Rust (`RiseStore` e catálogo)
- [x] Fazer essas chamadas com `Dispatchers.IO`
- [x] Representar o estado do ecrã: a carregar, pronto, erro
- [x] Voltar a ler os dados depois de cada gravação
- [x] Montar a navegação base entre ecrãs no Compose e testar o fluxo com o teu amigo
- [x] Ecrã inicial: começar ou retomar um treino (e acesso rápido ao perfil/peso corporal)
- [x] Ecrã de exercícios: criar e escolher
- [x] Ecrã de treino: adicionar séries
- [x] Input numérico grande, com botões +/− e incremento configurável
- [x] Mostrar os campos certos para cada tipo de exercício
- [x] Aceitar vírgula como separador decimal
- [x] Editar uma série e anular um apagamento
- [x] Manter o ecrã ligado durante o treino

**Feito quando:** fazes um treino real completo e repetir uma série exige no máximo 2 toques.

---

## Fase 5: Menos atrito

**Aprendes:** transações com várias tabelas, e notificações e ciclo de vida no Android.

- [x] Criar, editar e ordenar templates
- [x] Começar um treino a partir de um template
- [x] Copiar o último treino (numa transação; as séries copiadas só contam depois de confirmadas)
- [x] Mostrar "da última vez fizeste X" ao lado de cada exercício
- [x] Pré-preencher a série com esses valores
- [x] Temporizador de descanso baseado na hora de fim, não num contador em memória
- [x] Notificação no fim do descanso: pedir permissão e testar com o ecrã bloqueado (ver as regras atuais de alarmes na documentação Android)
- [x] Modelos de exemplo para apagar ou editar (Push, Pull, Pernas, Flexibilidade, Abdominais, Recuperação do joelho), com alvo de repetições ou de segundos
- [x] Seletor de minutos e segundos (duas rodas) nos exercícios por tempo
- [x] Abrir os detalhes do exercício (instruções e imagens) a partir do treino
- [x] Resumo na Home: dias treinados (últimos 7), treinos, séries e tempo (últimos 30) e séries por grupo muscular
- [x] Idioma: inglês e português de Portugal, à escolha no Perfil
- [x] Catálogo de exercícios inteiro (876 nomes e instruções) traduzido para português de Portugal; a pesquisa encontra os dois nomes, ignorando acentos

**Feito quando:** começas o treino habitual em menos de 10 segundos.

---

## Fase 6: Backup

**Aprendes:** `serde`, formatos com versão e acesso a ficheiros no Android.

Faz esta fase **antes de confiares o teu histórico à app**.

- [x] Exportar tudo para JSON com `schema_version` (`serde`, `serde_json`)
- [x] Escolher onde guardar com o Storage Access Framework
- [x] Importar: validar tudo primeiro, depois substituir numa única transação
- [x] Pedir confirmação antes de substituir dados
- [x] Teste: exportar → importar numa base vazia → dados iguais
- [x] Teste: ficheiro inválido não altera nada
- [x] Decidir se queres o Auto Backup do Android (ver `allowBackup` e as regras de backup): desligado (`allowBackup="false"`), a cópia é a que exportas
- [x] Guardar uma cópia fora do telemóvel e testar o restauro

**Feito quando:** recuperas todos os dados depois de limpar a app (de preferência, testa primeiro num emulador).

---

## Fase 6.5: Atualizações dentro da app

**Aprendes:** HTTP, coroutines, instalar APKs e permissões.

A app pergunta ao GitHub qual é a última release. O repo é público, por isso não precisa de token. Nenhum dado do utilizador é enviado.

### A. Avisar

- [x] Comparar versões em Rust, com testes
- [x] Adicionar a permissão `INTERNET`
- [x] Ler a última release do GitHub fora da thread da UI
- [x] Mostrar um aviso quando houver versão nova e abrir o download no browser
- [x] Confirmar que a app funciona normalmente sem rede

### B. Instalar

- [x] Descarregar o APK dentro da app
- [x] Abrir o instalador do Android (`FileProvider` e permissão para instalar apps)
- [x] Publicar uma versão nova (subir o `versionCode`) e confirmar que atualiza sem perder dados

**Feito quando:** uma versão nova chega ao telemóvel sem ires ao GitHub.

---

## Fase 8: A parte "inteligente"

**Aprendes:** iteradores, closures, genéricos e testes de regras.

### Separador Stats

A Home já tem um **resumo pequeno** (últimos 7 e 30 dias, séries por grupo muscular). O separador **Stats** é a versão completa dele: reaproveita a consulta `home_summary` (em `rust/src/stats.rs`) e alarga-a.

- [x] Peso corporal ao longo do tempo (já se regista no Perfil)
- [x] Evolução da força: PRs e 1RM estimado por exercício (ver as regras mais abaixo)
- [x] Calendário de dias treinados e frequência por semana e por mês
- [x] O que fizeste em cada tipo: séries e volume por grupo muscular e por modelo de treino (Push, Pull, Pernas...), por período
- [x] A Home passa a mostrar só o resumo e abre o Stats ao tocar
- [x] Stats: treinos, séries e tempo lado a lado em três cartões, como na Home. O cartão de volume sai porque era enganador e sem sentido
- [x] Gráficos de progressão: 1RM estimado por exercício e peso corporal ao longo do tempo

### Regras e sugestões

- [x] Histórico por exercício
- [x] PR de peso máximo
- [x] PR de repetições para um dado peso
- [x] PR de repetições ou tempo, em exercícios sem peso
- [x] 1RM estimado (por exemplo, Epley: `peso × (1 + reps/30)`, só como estimativa e para poucas reps)
- [x] Excluir aquecimentos dos PRs e do volume
- [x] Recalcular os PRs corretamente depois de editar ou apagar
- [x] Volume semanal (definir quando começa a semana e como contam os exercícios sem peso)
- [x] Progressão dupla: intervalo de reps e incremento por exercício
- [x] Explicar cada sugestão ("fizeste 12 em todas as séries")
- [x] A sugestão nunca altera dados sozinha
- [x] Nível de força estimado offline (comparar carga com peso corporal, sexo e idade usando tabelas de referência locais em Rust, sem precisar de internet). **Só fontes abertas**: nada de tabelas copiadas de sites comerciais (os termos do Strength Level proíbem). Usar:
  - as tabelas de percentis de van den Hoek et al. 2024 (CC BY 4.0, dados do OpenPowerlifting), sempre mostradas como "face a powerlifters de competição" e com a fonte indicada
  - uma escada de degraus feita a partir desses percentis (progresso até ao degrau seguinte, para quem está a começar também ver movimento)
  - o teu progresso pessoal (1RM estimado desde o primeiro treino), que não precisa de tabelas
- [x] Aviso "Novo PR!" quando confirmas uma série
- [x] Equilíbrio muscular: comparar séries de empurrar vs puxar e de cima vs baixo, e avisar de desequilíbrios
- [x] Objetivo semanal (dias por semana) e sequência de semanas em que foi cumprido
- [x] Testes: sem histórico, uma série, empate, série apagada, mudança de semana

**Feito quando:** cada número no ecrã pode ser confirmado à mão.

---

## Fase 9: Acabamentos

**Aprendes:** qualidade, CI e distribuição.

- [x] Tema escuro, botões grandes, texto legível
- [x] Tema personalizável (modo claro/escuro e cor de destaque), guardado em SharedPreferences no Kotlin (fora da base de dados de treino)
- [x] Estados vazios e mensagens de erro úteis
- [x] APK de release assinado (a chave **fora do Git**)
- [x] Partilhar uma rotina (com os exercícios personalizados e as imagens) num ficheiro `.workout`
- [x] Continuar um treino terminado sem querer (durante uma hora)
- [x] Escolher o ícone da app (escuro ou claro) no Perfil
- [x] Guardar uma cópia de segurança da chave de assinatura, fora do Git
- [x] GitHub Actions: `fmt`, `clippy`, `test` e build do APK
- [x] Unidades em lb (kg ou lb, à escolha no Perfil; a base de dados guarda sempre gramas)
- [x] Medir antes de otimizar: o tamanho do APK (APK Analyzer) e o tempo do Início e das Estatísticas com um histórico grande. Só se algo for grande ou lento demais, agir: voltar a ativar o R8 no release (regras para o JNA e o código do UniFFI, confirmando que a app arranca) ou corrigir a consulta lenta
- [x] Verificar a velocidade de leitura da base de dados: o separador Treinos e o catálogo de exercícios demoram um bocado a mostrar o conteúdo. Descobrir onde se perde o tempo (a consulta, carregar tudo de uma vez, traduções, imagens) antes de mudar o que quer que seja, e depois corrigir (por exemplo, uma consulta mais leve, carregar por partes, ou um estado de a carregar que apareça logo) (medido no PC com `cargo test --release perf -- --ignored --nocapture`: a abertura passou de ~22 ms para ~1 ms, porque os dados do catálogo só são copiados quando mudam, e a pesquisa deixou de levar as instruções; as imagens do catálogo vêm da Internet e podem pesar mais. Tempos no telemóvel: Logcat, etiqueta `RiseTiming`)
- [x] Animações e UX para dar mais vida à app (branch `feat/ui`). Ideia: movimento curto (150–300 ms), que nunca bloqueia o toque, mais expressivo só nos momentos raros (recorde, fim de treino) e quase nulo no que se repete (séries). Assinatura: "subir", com o stickman do logo a levantar
  - [x] `Motion.kt`: durações e molas num só sítio
  - [x] Confirmar série: vibração, botão que "afunda" e visto que aparece
  - [x] Recorde (PR): o aviso sobe com mola, o stickman levanta e vibração mais forte
  - [x] Trocar de exercício com slide na direção certa
  - [x] Exercício ↔ descanso com fade; anel suave e vibração no fim do descanso
  - [x] Transições entre ecrãs (tabs com fade, páginas com slide)
  - [x] Gesto de voltar com pré-visualização (predictive back)
  - [x] O gesto de voltar "segue o dedo": a página inteira vai para a direita, rígida, atrás do dedo (sem fade nem escala) e a de trás volta da esquerda, um terço da largura, para dar profundidade; se largares antes do meio, cancela e a página volta ao sítio. Ao abrir é o inverso: a página nova entra inteira pela direita. Cada página tem um fundo opaco para a de baixo não aparecer pelos intervalos. As transições de `pop` são lineares e com a duração toda, porque o gesto faz scrub delas. A barra de baixo está sempre por baixo das páginas: as páginas cheias deslizam por cima dela e, ao voltar, descobrem-na pelo mesmo movimento (e o gesto), em vez de ela aparecer de repente
  - [x] Barra inferior: o indicador desliza entre separadores
  - [x] Barras e meta semanal crescem ao abrir o ecrã
  - [x] Números dos cartões de estatísticas contam até ao valor
  - [x] Gráficos desenham-se ao abrir
  - [x] Dias da semana preenchem em cascata
  - [x] Listas com `animateItem()` (reordenar, apagar, inserir): só o catálogo de exercícios é uma lista "lazy"; as outras são colunas normais, onde `animateItem()` não existe
  - [x] Apagar série com saída suave e "Desfazer": o bloco das séries ajusta a altura devagar e o aviso "Desfazer" entra a subir (as séries estão numa coluna normal, por isso a linha apagada não tem animação de saída própria)
  - [x] Entrada escalonada no Início e nos Treinos (só à primeira abertura; os cartões das rotinas ficam de fora porque se arrastam)
  - [x] A carregar com esqueleto (shimmer) só se demorar
  - [x] O esqueleto com brilho que varre os blocos (em vez de só pulsar) e a substituir o texto "A carregar" ao abrir um exercício, um treino, o perfil, uma rotina e a importação
  - [x] Estados vazios com o stickman e uma ação clara
  - [x] Micro-detalhes: cores animadas nos `Pill` e botões, estado de pressionado
  - [x] Resumo do treino ao terminar (duração, exercícios, séries e recordes). O volume fica de fora: é uma regra do Rust (aquecimentos, halteres) e ainda não há uma função que o dê por treino. Os recordes vêm dos avisos "Novo PR!" dados durante o treino (o Rust compara cada série com todas as outras, por isso não dá para os recalcular depois); perdem-se se o Android fechar a app a meio do treino
  - [x] Acessibilidade: separadores da barra inferior com `Role.Tab`
  - [x] Elementos partilhados (cartão → detalhe): experimentados e **removidos**. O título e a imagem voavam do cartão para a página nova (`SharedTransitionLayout`), mas ao voltar a página que sai tapava a lista e o cabeçalho do exercício tinha um salto no fim. Ficou a página inteira a deslizar (e o gesto de voltar a seguir o dedo), que é mais simples e fica melhor
  - [x] Verificar no telemóvel: fluidez, bateria e animações desligadas no sistema
- [x] Capturas de ecrã automáticas no emulador (nunca no telemóvel): `.\screenshots.ps1` compila o Rust também para x86_64 (`build-rust.ps1 -Emulator`, só na pasta de debug), arranca o emulador, instala a app e corre o `ScreenshotsTest`, que importa dados de demonstração (`DemoData`, um backup gerado com datas relativas a hoje) e fotografa 8 ecrãs em claro e escuro, em português e inglês (32 imagens, com a barra de estado limpa). As imagens ficam em `screenshots/`, fora do Git
- [x] README: acrescentar capturas de ecrã (e reorganizar como o do `gym-checkin`: imagem no topo com claro/escuro, ecrãs, porquê, o que faz, para quem programa com diagrama, instalar, desenvolvimento e documentação). As imagens saem de `readme-images.ps1` (chamado no fim do `screenshots.ps1`) para `docs/screenshots/`
- [x] Trocar a mensagem de que há uma atualização disponível por um pop-up ao abrir a app, caso haja (só uma vez por abertura, só nos separadores e nunca a meio de um treino; "Ver atualização" abre o Perfil no botão de atualizar e "Mais tarde" fecha; se verificares à mão no Perfil, não aparece)
- [x] Treinos (experiência, reverter se não ficar bem): só "Novo treino" fica como botão principal; "Ver últimos treinos" e "Catálogo" passam a duas ligações pequenas e "Importar rotina" vai para o menu ⋮ ao lado do título, para as rotinas subirem no ecrã
- [x] Início (experiência, reverter se não ficar bem): "Começar treino vazio" fica fixo em baixo, por cima da barra, quando não há treino aberto (com treino aberto, o cartão "Continuar" é a ação principal)
- [x] Perfil dividido em "Preferências" (aparência e treino) e "Dados" (sobre ti, peso, backup, atualizações e apagar tudo); enquanto carrega, mostra já o título e os dois separadores, com blocos só onde faltam dados
- [x] A carregar sem texto, por ordem de preferência: 1) a estrutura real já no ecrã e blocos só onde faltam dados (Perfil, Treinos, Stats, Histórico); 2) nada e o conteúdo entra com um fade curto, `fadeInIf` (detalhe do exercício, treino, rotina, importação, resumo); 3) blocos com a forma e o tamanho reais, `Skeleton` e `SkeletonBlock` (cartões das rotinas, histórico, catálogo, os três cartões e os gráficos do Stats)
- [x] Treinos: "Ver últimos treinos" e "Catálogo" em duas metades iguais com o texto centrado, alinhadas com o botão de cima
- [x] Resumo do treino com a lista do que foi feito (cada exercício com as séries registadas), para a página não ficar vazia
- [x] Alguns testes de UI para o fluxo principal (depois de fazer mudanças na ui): `MainFlowTest` tem 4 testes que correm no emulador com os dados de demonstração (treinar a partir de uma rotina e ver o resumo; abrir rotina → exercício → voltar, que cobre a navegação nos dois sentidos; Perfil em Preferências e Dados; começar um treino vazio no Início). Localmente: `.\ui-tests.ps1`. No GitHub: o job `ui-tests` do `ci.yml` corre em cada PR, mas não é obrigatório para fundir até provar que é estável (o emulador do Actions não foi testado ainda)
### Funcionalidades novas

- [x] Gráfico de recordes (PRs) ao longo do tempo no detalhe do exercício
- [x] Substituir um exercício num treino a decorrer, sem perder as séries já feitas
- [x] Imagens do catálogo (1746) incluídas na app, em `app/src/main/assets/exercises`: aparecem logo e funcionam offline (a APK passa a ter cerca de 115 MB)
- [x] Reordenar os treinos arrastando o cartão pelos seis pontos (os favoritos ficam em cima e reordenam-se entre si); a ordem fica guardada e vai no backup

### Versão 1.1.0 (a partir de feedback)

- [x] "Mais uma série": quando um exercício está completo, o botão grande oferece mais uma série (os campos vêm prontos com a última série) e "Próximo exercício" / "Terminar treino" passa para baixo dele; o ecrã de descanso também a oferece. A etiqueta continua como "Série 4" depois do plano, e uma série extra no último exercício também começa um descanso
- [x] Vista geral do treino: os três pontos no canto superior direito do treino abrem uma folha com todos os exercícios, as séries feitas ("2 de 3 séries"), o que foi registado e o exercício onde estás destacado; toca num para saltar para ele
- [x] Home: a semana é tocável. Toca num dia para ver o treino feito nele (nome, hora, exercícios, séries); toca no cartão para ver os detalhes com "Repetir este treino". "Ver estatísticas" passa a "Expandir calendário"
- [x] Página do calendário do mês (setas de mês, segunda-feira primeiro, um quadrado por dia) com os mesmos cartões do dia por baixo. Os quadrados e os cartões vêm da mesma lista de treinos, por isso um dia preenchido tem sempre um treino. Só Kotlin: não foi preciso nenhuma função nova em Rust
- [x] O calendário estilo GitHub sai das Estatísticas, porque o calendário do mês o substitui
- [x] Versão 1.1.0 (`versionCode` 9)

### Versão 1.2.0 (a partir de feedback)

- [x] Contagem decrescente nos exercícios por tempo: as duas rodas (minutos e segundos) ficam dentro de um anel e o botão grande diz "Começar" em vez de "Já acabei esta série". Depois de começar, as rodas dão lugar ao tempo a descer e o anel esvazia, como no ecrã de descanso. Uma vibração (e uma notificação, se a app estiver em segundo plano) avisa quando acaba
- [x] Durante a contagem (e depois de acabar): "Já acabei esta série" guarda o tempo que foi mesmo feito (todo, se chegou ao fim, ou o que fizeste, se paras antes) e passa ao descanso; "+30 s" junta tempo; "Cancelar" larga a contagem sem guardar nada
- [x] O valor do "+N s" escolhe-se no Perfil (15, 30, 45 ou 60 s). "Registar sem temporizador" mantém a forma antiga, para quando não tens o telemóvel à mão
- [x] A contagem é uma hora de fim guardada em SharedPreferences, como o descanso (`SetTimer`, com o seu próprio alarme), por isso continua certa se a app for fechada ou o telemóvel adormecer. Só Kotlin: não foi preciso nenhuma função nova em Rust
- [x] A página do treino tem uma ação principal: por baixo do botão grande fica só o que é sobre a série que tens à frente (mais uma série, registar sem temporizador, +N s, cancelar). Adicionar exercício, Substituir exercício e Terminar treino passaram para o menu de três pontos no canto superior direito, junto à vista do treino. A linha por baixo do botão mantém a altura, para o botão não saltar entre estados
- [x] Teste de UI do fluxo (a prancha da rotina de demonstração): começar, contar, acabar, descanso, e o menu
- [x] Versão 1.2.0 (`versionCode` 10)

### Versão 1.3.0 (a partir de feedback)

- [x] A página do treino lembra-se do exercício em que estavas (pelo id, em SharedPreferences): sair, ir à Home ou abrir pela notificação já não volta ao primeiro exercício por fazer. Depois da última série de um exercício, "Continuar" vai para o próximo que ainda tem séries (ou um saltado antes, se os seguintes estiverem feitos)
- [x] Reordenar os exercícios de um treino a decorrer: "Reordenar" na vista do treino mostra setas para cima e para baixo em cada exercício (só este treino muda, a rotina mantém a ordem). Rust: `move_workout_exercise`, que funciona mesmo com buracos nas posições
- [x] Descanso: um exercício novo numa rotina não tem descanso próprio, por isso usa o do Perfil. Uma rotina pode ter o seu descanso ("Padrão (1:30)" até ser mudado) e cada exercício continua a poder ter o seu, com "Usar o padrão" para voltar. Os 90 s automáticos antigos passam a "padrão" (migração 006)
- [x] O músculo principal de cada exercício na vista do treino, na página do exercício, na rotina e no editor, marcado "igual ao anterior" quando dois seguidos trabalham o mesmo músculo
- [x] Notificações: terminar um descanso (ou uma série com tempo) dentro da app apaga a notificação. Tocar na notificação abre a página do treino (o descanso que acabou), não a Home
- [x] A página do treino fecha com um X (a seta por baixo muda de exercício)
- [x] Como se regista cada exercício de uma rotina: três interruptores, peso, repetições e tempo, em qualquer mistura com repetições ou tempo (6 tipos). Escolhe-se no editor da rotina, passa para o treino e para um treino repetido, e fica nas cópias de segurança e nas rotinas partilhadas. Rust: `LogType` com `WeightTime`, `RepsTime` e `WeightRepsTime`, `SetValue` com os mesmos três, `log_type_parts` / `log_type_from_parts`, e uma coluna `log_type` em `template_exercise` e `workout_exercise` (NULL: o tipo do próprio exercício). A tabela `exercise` continua só com os três tipos básicos
- [x] "Terminaste o treino sem querer?" sai da Home e passa para a página desse treino (aberta a partir da semana na Home ou do histórico), como um "Continuar este treino" pequeno por baixo de "Repetir", e só durante uma hora
- [x] Home: a semana (calendário) vem primeiro, depois os favoritos, o histórico e o resto
- [x] Teste de que uma base de dados da 1.2.0 (rotinas, treinos acabados e a decorrer) abre com os dados todos
- [x] Versão 1.3.0 (`versionCode` 11)

### Versão 1.4.0 (a partir de feedback)

- [x] Tudo o que se ordena (rotinas, exercícios de uma rotina, exercícios de um treino a decorrer) ordena-se da mesma forma: arrastar o cartão pelos seis pontos à esquerda. Sem setas e sem modo "Reordenar"; um leitor de ecrã tem "Subir" e "Descer" como ações do puxador. `ReorderableColumn` e `DragHandle` em `Reorder.kt`. Rust: `reorder_template_exercises` e `reorder_workout_exercises` recebem a lista inteira na nova ordem, numa transação, e recusam uma lista com ids a mais, a menos ou repetidos. A regra ficou no `CLAUDE.md`
- [x] O cartão de cada exercício no editor da rotina ficou leve: só o puxador, o exercício (toque para ver os detalhes) e uma seta. Uma linha resume o plano ("3 × 10 · Descanso padrão"); a seta abre as definições (o que registar, séries, repetições ou tempo, descanso) e "Remover da rotina" fica no fim delas
- [x] Repetições por lado: um exercício com repetições pode ser contado "Cada lado" (escolhe-se na rotina, como o tipo, e passa para o treino). No treino aparecem dois campos, esquerda e direita; o da direita acompanha o da esquerda até ser mudado. A série lê-se "15 esq. + 14 dir.". Para recordes, 1RM e volume, uma série por lado conta como o lado mais fraco (`COUNTED_REPS_SQL`). Migração 007: `per_side` em `template_exercise` e `workout_exercise`, `reps_right` em `set_entry` (`reps` fica com o lado esquerdo). Fica nas cópias de segurança e nas rotinas partilhadas
- [x] Os números são do exercício, não do treino: "Da última vez" vem da última vez que o exercício foi mesmo feito, em qualquer treino (um treino onde foi saltado já não esconde o anterior). A página do exercício mostra também o recorde. Os campos começam com a mesma série da última vez (a série 2 com a série 2), e "Repetir" um treino planeia os últimos números de cada exercício em vez dos desse treino antigo
- [x] Um exercício feito por lado e também juntas tem dois conjuntos de números: recordes, "Novo recorde!", o gráfico e o histórico, "da última vez", "Repetir" e os exercícios principais das Estatísticas usam só as séries feitas da mesma forma (`workout_exercise.per_side`), por isso mudar de forma nunca dá um recorde falso. A página do exercício oferece "Juntas / Cada lado" quando foi feito das duas formas. Se esta forma nunca foi feita, a última vez vem da outra e as repetições são convertidas (`reps_for_mode`: 30 juntas passam a 15 por lado, 15 + 14 passam a 29)
- [x] Testes: base de dados da 1.3.0 abre com os dados todos, reordenar por lista, repetições por lado (regras, edição, cópia de segurança), "da última vez" com um treino saltado e repetir com os últimos números, por lado e juntas com recordes e última vez próprios
- [x] Versão 1.4.0 (`versionCode` 12)

### Versão 1.4.1 (a partir de feedback)

- [x] Apagar os dados de um exercício: no fim do histórico na página do exercício, "Apagar os dados deste exercício" (a vermelho, depois de uma confirmação que diz que não dá para desfazer) apaga todas as séries registadas dele, da forma que está a ser mostrada (juntas ou cada lado), para poder tirar números registados mal antes de existirem as repetições por lado. Recordes, gráficos, "da última vez" e o histórico são calculados de novo sem elas. Ficam: a outra forma, o exercício, a sua gama de repetições e o treino que está a decorrer. Os treinos que ficam sem nenhum exercício continuam no histórico. Rust: `delete_exercise_history(exercise_id, per_side)`, numa transação, só treinos terminados, as séries saem com a sua entrada (as chaves estrangeiras apagam em cascata)
- [x] Teste: só a forma escolhida é apagada, a outra forma e um treino a decorrer ficam intactos, e as formas, recordes e histórico ficam certos depois
- [x] Versão 1.4.1 (`versionCode` 13)
