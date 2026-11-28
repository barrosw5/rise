[English](ROADMAP.md) | **Português**

# ROADMAP: Rise, app de treino (Android, offline-first, Kotlin + Rust)

## Como usar este ficheiro

- Marca `[x]` só quando o passo funciona **e consegues explicá-lo por palavras tuas**.
- Segue as fases por ordem. Cada uma acaba com algo que funciona.
- O código Rust e Kotlin é escrito por ti. Usa a IA para explicar conceitos e erros e para rever, não para gerar a solução.
- Quando bloqueares: lê o erro todo, tenta durante 20–30 minutos e depois pede uma pista.
- No fim de cada fase, escreve 3 coisas que aprendeste em `docs/learning.md`.
- Não há prazos. Faz um passo pequeno de cada vez.

## Regras do projeto

- Os dados vivem no telemóvel. Não há servidor, contas nem permissão `INTERNET`.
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
│   ├── migrations/
│   └── src/
├── docs/learning.md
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
- [ ] No SDK Manager > SDK Tools, instalar **NDK (Side by side)** e **Command-line Tools**
- [ ] Instalar Rust com o [rustup](https://rustup.rs) (no Windows, aceitar as C++ Build Tools)
- [ ] `rustup target add aarch64-linux-android x86_64-linux-android`
- [ ] `cargo install cargo-ndk`
- [ ] Ativar as opções de programador e a depuração USB no telemóvel
- [ ] Android Studio > New Project > **Empty Activity** (a de Compose)
  - Name: `Rise`
  - Package: `dev.barrosw5.rise`
  - Build configuration: Kotlin DSL
- [ ] Correr a app vazia no telemóvel
- [ ] Na raiz do projeto: `cargo new --lib rust --name rise-core --vcs none`
- [ ] Preparar o `.gitignore` da raiz:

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

- [ ] Criar `README.md` (o que é, em 3 linhas) e `docs/learning.md`
- [ ] Copiar o `ROADMAP.md` e o `ROADMAP.pt.md` para a raiz
- [ ] Criar o repo local:

```powershell
git init -b main
git add .
git status          # check what is going in
git commit -m "chore: initial project"
```

- [ ] Quando o quiseres no GitHub, criar um repo vazio e privado chamado `rise` e correr:

```powershell
git remote add origin https://github.com/barrosw5/rise.git
git push -u origin main
```

O `Cargo.lock` vai para o Git, porque isto é uma aplicação.

**Feito quando:** a app abre no telemóvel e o repo tem o primeiro commit.

---

## Fase 1: Bases de Rust e Kotlin

**Aprendes:** o suficiente para não copiares a ponte às cegas. Não precisas de saber tudo antes de avançar.

Rust ([The Book](https://doc.rust-lang.org/book/) + [Rustlings](https://rustlings.rust-lang.org)):

- [ ] Capítulos 1–3: sintaxe, tipos, funções
- [ ] Capítulo 4: ownership e borrowing (sem pressa)
- [ ] Capítulos 5–6: `struct`, `enum`, `match`, `Option`
- [ ] Mini exercício: função que recebe séries e calcula o volume, com 3 testes

Kotlin ([Tour oficial](https://kotlinlang.org/docs/kotlin-tour-welcome.html) + [Android Basics with Compose](https://developer.android.com/courses/android-basics-compose/course)):

- [ ] Tipos, funções, `val`/`var`, null safety
- [ ] `data class`, `sealed interface`, lambdas, coleções
- [ ] Compose: composables, estado, recomposição
- [ ] Mini exercício: ecrã com um contador de repetições

**Feito quando:** explicas a diferença entre `String` e `&str`, e entre `Option<T>` e `T?`.

---

## Fase 2: A ponte Kotlin ↔ Rust

**Aprendes:** bibliotecas nativas, FFI, macros e o build.

Referências: [guia do UniFFI](https://mozilla.github.io/uniffi-rs/) e [cargo-ndk](https://github.com/bbqsrc/cargo-ndk). Confirma as versões atuais antes de começar.

- [ ] Em `rust/`: `cargo add uniffi`
- [ ] No `Cargo.toml`:

```toml
[lib]
crate-type = ["lib", "cdylib"]

[[bin]]
name = "uniffi-bindgen"
path = "uniffi-bindgen.rs"
```

- [ ] Criar `rust/uniffi-bindgen.rs` com um `main` que chama `uniffi::uniffi_bindgen_main()`
- [ ] No topo de `lib.rs`: `uniffi::setup_scaffolding!();`
- [ ] Escrever uma função `greeting(name: String) -> String` com `#[uniffi::export]`
- [ ] Compilar para Android (dentro de `rust/`):

```powershell
cargo ndk -t arm64-v8a -o ../app/src/main/jniLibs build --release
```

- [ ] Gerar os bindings (dentro de `rust/`, caminho da biblioteca em Windows):

```powershell
cargo build --release
cargo run --features=uniffi/cli --bin uniffi-bindgen -- generate --library target/release/rise_core.dll --language kotlin --out-dir ../app/src/main/java
```

- [ ] Adicionar a dependência **JNA** em formato `@aar` ao `app/build.gradle.kts`
- [ ] Chamar `greeting` a partir de um botão em Compose
- [ ] Juntar os dois comandos em `build-rust.ps1`, de forma a parar se um deles falhar
- [ ] Mudar o texto no Rust, correr o script e confirmar a mudança no telemóvel

Notas:
- `arm64-v8a` serve a maioria dos telemóveis recentes. Para um emulador num PC x86, junta `-t x86_64`.
- Automatizar no Gradle fica para mais tarde.

**Feito quando:** um texto criado em Rust aparece no teu telemóvel.

---

## Fase 3: Modelo de domínio

**Aprendes:** modelar com tipos, módulos, erros e testes (Book: capítulos 7–11).

- [ ] Escrever em papel o que é: exercício, template, treino e série
- [ ] Decidir os tipos de exercício: peso + reps, só reps, tempo
- [ ] Decidir os tipos de série: aquecimento, normal
- [ ] Representar o resultado de uma série com um `enum`, para impedir combinações inválidas
- [ ] Guardar pesos em **gramas inteiros** (22,5 kg = 22500)
- [ ] Decidir o significado do peso: total na barra ou por haltere; peso extra no peso corporal
- [ ] Guardar datas como instantes UTC e converter só para mostrar
- [ ] Validar dados (reps > 0, peso ≥ 0, duração > 0)
- [ ] Criar um tipo de erro próprio (`thiserror`), sem `unwrap()` no código da app
- [ ] Testes para casos válidos e inválidos
- [ ] `cargo fmt`, `cargo clippy` e `cargo test` sem problemas

**Feito quando:** o domínio está testado no PC, sem precisar do Android.

---

## Fase 4: Dados em SQLite

**Aprendes:** SQL, transações, migrações, `Result`, traits e partilha segura entre threads (Book: capítulo 16).

- [ ] `cargo add rusqlite --features bundled`
- [ ] Desenhar as tabelas: `exercise`, `template`, `template_exercise`, `workout`, `workout_exercise`, `set_entry`
- [ ] Definir chaves estrangeiras e ativar `PRAGMA foreign_keys = ON`
- [ ] Criar a primeira migração e controlar a versão com `PRAGMA user_version`
- [ ] Criar um objeto `RiseStore` que guarda a ligação num `Mutex`
- [ ] Exportá-lo com UniFFI, com erros que cheguem ao Kotlin como exceções
- [ ] No Kotlin, obter o caminho com `context.getDatabasePath("rise.db")` e garantir que a pasta existe
- [ ] Criar e listar exercícios
- [ ] Iniciar um treino, gravar uma série, terminar o treino
- [ ] Gravar **cada série no momento**, não só no fim
- [ ] Usar parâmetros nas queries, nunca concatenar texto
- [ ] Testes com base de dados em memória
- [ ] Teste de migração: dados da versão antiga continuam lá

**Feito quando:** gravas uma série, forças o fecho da app, reabres e ela está lá.

---

## Fase 5: Registar um treino (MVP)

**Aprendes:** ViewModel, `StateFlow`, coroutines, navegação e listas em Compose.

- [ ] Desenhar os ecrãs em papel e pedir a opinião do teu amigo
- [ ] Criar um repositório Kotlin que é o único a chamar o Rust
- [ ] Fazer essas chamadas com `Dispatchers.IO`
- [ ] Representar o estado do ecrã: a carregar, pronto, erro
- [ ] Voltar a ler os dados depois de cada gravação
- [ ] Ecrã inicial: começar ou retomar um treino
- [ ] Ecrã de exercícios: criar e escolher
- [ ] Ecrã de treino: adicionar séries
- [ ] Input numérico grande, com botões +/− e incremento configurável
- [ ] Mostrar os campos certos para cada tipo de exercício
- [ ] Aceitar vírgula como separador decimal
- [ ] Editar uma série e anular um apagamento
- [ ] Manter o ecrã ligado durante o treino

**Feito quando:** fazes um treino real completo e repetir uma série exige no máximo 2 toques.

---

## Fase 6: Menos atrito

**Aprendes:** transações com várias tabelas, e notificações e ciclo de vida no Android.

- [ ] Criar, editar e ordenar templates
- [ ] Começar um treino a partir de um template
- [ ] Copiar o último treino (numa transação; as séries copiadas só contam depois de confirmadas)
- [ ] Mostrar "da última vez fizeste X" ao lado de cada exercício
- [ ] Pré-preencher a série com esses valores
- [ ] Temporizador de descanso baseado na hora de fim, não num contador em memória
- [ ] Notificação no fim do descanso: pedir permissão e testar com o ecrã bloqueado (ver as regras atuais de alarmes na documentação Android)

**Feito quando:** começas o treino habitual em menos de 10 segundos.

---

## Fase 7: Backup

**Aprendes:** `serde`, formatos com versão e acesso a ficheiros no Android.

Faz esta fase **antes de confiares o teu histórico à app**.

- [ ] Exportar tudo para JSON com `schema_version` (`serde`, `serde_json`)
- [ ] Escolher onde guardar com o Storage Access Framework
- [ ] Importar: validar tudo primeiro, depois substituir numa única transação
- [ ] Pedir confirmação antes de substituir dados
- [ ] Teste: exportar → importar numa base vazia → dados iguais
- [ ] Teste: ficheiro inválido não altera nada
- [ ] Decidir se queres o Auto Backup do Android (ver `allowBackup` e as regras de backup)
- [ ] Guardar uma cópia fora do telemóvel e testar o restauro

**Feito quando:** recuperas todos os dados depois de limpar a app (de preferência, testa primeiro num emulador).

---

## Fase 8: Usar a sério

**Aprendes:** o que realmente incomoda numa app.

- [ ] Confirmar que o telemóvel do teu amigo é Android e instalar-lhe a app
- [ ] Pedir-lhe que a use em treinos reais e anotar o feedback
- [ ] Fazer pelo menos 6 treinos reais
- [ ] Anotar cada momento de atrito
- [ ] Corrigir os 3 piores
- [ ] Decidir quais as funcionalidades da fase 9 que fazem falta

**Feito quando:** preferes usar a tua app às notas do telemóvel.

---

## Fase 9: A parte "inteligente"

**Aprendes:** iteradores, closures, genéricos e testes de regras (Book: capítulos 10 e 13).

- [ ] Histórico por exercício
- [ ] PR de peso máximo
- [ ] PR de repetições para um dado peso
- [ ] PR de repetições ou tempo, em exercícios sem peso
- [ ] 1RM estimado (por exemplo, Epley: `peso × (1 + reps/30)`, só como estimativa e para poucas reps)
- [ ] Excluir aquecimentos dos PRs e do volume
- [ ] Recalcular os PRs corretamente depois de editar ou apagar
- [ ] Volume semanal (definir quando começa a semana e como contam os exercícios sem peso)
- [ ] Progressão dupla: intervalo de reps e incremento por exercício
- [ ] Explicar cada sugestão ("fizeste 12 em todas as séries")
- [ ] A sugestão nunca altera dados sozinha
- [ ] Testes: sem histórico, uma série, empate, série apagada, mudança de semana

**Feito quando:** cada número no ecrã pode ser confirmado à mão.

---

## Fase 10: Acabamentos

**Aprendes:** qualidade, CI e distribuição.

- [ ] Tema escuro, botões grandes, texto legível
- [ ] Estados vazios e mensagens de erro úteis
- [ ] GitHub Actions: `fmt`, `clippy`, `test` e build do APK
- [ ] Alguns testes de UI para o fluxo principal
- [ ] Medir antes de otimizar
- [ ] APK de release assinado (a chave **fora do Git**, com cópia de segurança)
- [ ] Exportar um backup antes de trocar a versão de debug pela de release (a assinatura é diferente e obriga a desinstalar)
- [ ] README com capturas, arquitetura e razões das decisões

---

## Mais tarde, só se fizer falta

- Gráficos de progressão
- Escadas de progressão (por exemplo, variantes de flexões)
- Unidades em lb
- Importar de outras apps
- Widget

## Rotina para cada tarefa

1. Escolhe uma caixa.
2. Escreve em 2–3 frases o que vais fazer.
3. Se for uma regra em Rust, escreve primeiro um teste.
4. Implementa.
5. Corre os testes e experimenta no telemóvel.
6. Pede uma revisão e percebe cada sugestão antes de a aplicar.
7. Faz um commit pequeno e marca a caixa.
