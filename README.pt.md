# Rise

![Release](https://img.shields.io/github/v/release/barrosw5/rise?label=Release&color=5FD97E)
![Plataforma](https://img.shields.io/badge/Plataforma-Android%207.0%2B-3DDC84?logo=android&logoColor=white)
![UI](https://img.shields.io/badge/UI-Kotlin%20%2B%20Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
![Core](https://img.shields.io/badge/Core-Rust%20%2B%20UniFFI-DEA584?logo=rust&logoColor=black)
![BD](https://img.shields.io/badge/BD-SQLite-003B57?logo=sqlite&logoColor=white)
![Modo](https://img.shields.io/badge/Modo-Offline--first-444)
![Licen%C3%A7a](https://img.shields.io/badge/Licen%C3%A7a-MIT-green)

[English](README.md) · **Português**

Uma app de treino para Android que funciona sem internet. Escolhes um treino, segues um exercício de cada vez, descansas com um temporizador em tempo real e vês os teus recordes a crescer. Tudo fica no telemóvel: sem conta, sem servidor.

**Descarregar:** [última release](https://github.com/barrosw5/rise/releases/latest) (APK para Android 7.0 ou superior; vê a [instalação](#instalação))

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/tour-dark-pt.png">
  <img src="docs/screenshots/tour-light-pt.png" alt="Uma volta pela app: início, um treino, o treino a decorrer e as estatísticas" width="100%">
</picture>

## Ecrãs

| Início | Treinos | Um treino |
| --- | --- | --- |
| <img src="docs/screenshots/home-dark-pt.png" alt="Início: treino favorito, a semana, objetivo semanal e nível de força" width="260"> | <img src="docs/screenshots/workouts-light-pt.png" alt="Treinos: os teus treinos, com favoritos e arrastar para reordenar" width="260"> | <img src="docs/screenshots/routine-dark-pt.png" alt="Um treino aberto: exercícios com séries, repetições e último peso" width="260"> |

| Um exercício | Estatísticas | Treino a decorrer |
| --- | --- | --- |
| <img src="docs/screenshots/exercise-light-pt.png" alt="Um exercício: imagens, a próxima sugestão e os teus recordes" width="260"> | <img src="docs/screenshots/stats-dark-pt.png" alt="Estatísticas: treinos, séries, tempo, nível de força e treinos por semana" width="260"> | <img src="docs/screenshots/workout-dark-pt.png" alt="Treino a decorrer: a série atual e um só botão grande para a acabar" width="260"> |

## Porquê

Numa app de treino, a rede nem sempre existe, e não devia ser preciso criar uma conta para registar uma série. O Rise guarda tudo no telemóvel e funciona sem internet, com os recordes, as estatísticas e as sugestões a sair dos teus próprios treinos.

Nasceu também como projeto de aprendizagem (de Rust e de Kotlin), construído passo a passo: vê o [roadmap](ROADMAP.pt.md).

## O que faz

- **Catálogo de exercícios**: mais de 870 exercícios com pesquisa e filtros (músculo, equipamento, força, nível, mecânica, categoria). Arrasta para ver as imagens, lê as instruções e cria os teus próprios exercícios com as tuas fotos.
- **Treinos**: cria os teus, marca favoritos, reordena arrastando e abre um para ver o que tem (séries, repetições e último peso) antes de começar. Podes partilhar um treino num ficheiro `.workout`.
- **Um exercício de cada vez**: o treino mostra a série em que estás (2/3) e um só botão grande para a acabar, e passa depois ao exercício seguinte. Queres mais do que o planeado? "Mais uma série" acrescenta uma, e os três pontos mostram o treino todo para saltares entre exercícios.
- **Temporizador de descanso**: um anel que desce em tempo real com um botão +30 s, e uma notificação quando o descanso acaba, mesmo com o telemóvel bloqueado.
- **Valores inteligentes**: cada série começa com o que fizeste da última vez; uma sugestão de progressão diz quando subir o peso; as séries de aquecimento ficam fora dos recordes.
- **Resumo do treino**: ao terminar, vês o tempo, os exercícios, as séries, os recordes batidos e o que fizeste em cada exercício.
- **Calendário**: toca num dia da semana na Home para ver o treino que fizeste, ou expande o calendário do mês e vai para trás no tempo.
- **Últimos treinos**: revê todas as séries que fizeste e repete um treino com um toque.
- **Estatísticas**: recordes pessoais, 1RM estimado, nível de força, progresso por exercício, volume semanal, séries por grupo muscular e peso corporal ao longo do tempo.
- **Os teus dados são teus**: exporta tudo para um ficheiro JSON e importa de volta. A importação é validada antes de substituir seja o que for.
- **Temas**: claro, escuro ou do sistema, cinco cores de destaque incluindo um modo preto e branco.
- **Dois idiomas**: português europeu e inglês, incluindo os nomes e as instruções dos exercícios.
- **Atualiza-se por dentro**: a app avisa quando há uma versão nova e instala-a sem perderes os dados.

## Para quem programa

- **Regras no Rust, ecrãs no Kotlin:** o Kotlin nunca escreve SQL e o Rust não sabe nada de ecrãs. Recordes, 1RM, progressão e níveis de força são regras do Rust, com testes.
- **Importação segura:** o ficheiro é validado antes de se escrever uma única linha, e a escrita é uma só transação: se algo falhar, a base de dados fica exatamente como estava.
- **Um temporizador que não mente:** guarda *quando acaba*, não um contador, por isso continua certo se a app for fechada. Um alarme envia a notificação.
- **Offline de verdade:** sem conta, sem servidor, sem análise de utilização. A internet só entra para as atualizações da app e a app funciona sem ela.
- **Movimento com critério:** as durações e as molas estão num só ficheiro (`Motion.kt`); as páginas entram inteiras pela direita, e o gesto de voltar leva a página atrás do dedo (e ela volta ao sítio se cancelares). O movimento é curto e nunca bloqueia o toque.
- **Testado:** `cargo test` nas regras e na base de dados; o GitHub Actions corre `fmt`, `clippy`, os testes Rust, o lint e a build do APK; os testes de UI correm num emulador (`.\ui-tests.ps1`).
- **Imagens geradas por um robô:** as capturas acima saem de `.\screenshots.ps1`, que abre cada ecrã num emulador com dados de demonstração, em claro e escuro, em português e inglês.

```mermaid
flowchart LR
  ui["Compose (ecrãs)"] -- eventos --> vm["ViewModel"]
  vm -- estado --> ui
  vm -- fora da thread da UI --> bindings["Bindings UniFFI"]
  bindings --> core["Rust: regras + rusqlite"]
  core --> db[("rise.db")]
```

- O **Compose** só desenha. Os **ViewModels** guardam o estado de cada ecrã. O **Rust** é dono das regras e da base de dados.

## Instalação

1. Abre a [última release](https://github.com/barrosw5/rise/releases/latest) e descarrega o `rise-<versão>.apk`.
2. No telemóvel, permite instalar apps a partir do navegador ou do gestor de ficheiros quando o Android perguntar ("instalar apps desconhecidas").
3. Abre o APK e toca em **Instalar**. Para atualizar, instala o APK novo por cima do antigo: os teus dados mantêm-se.
4. Se o Google Play Protect avisar que a app é desconhecida ou não foi analisada, toca em **Mais detalhes → Instalar mesmo assim**. A app não está na Play Store, por isso o Play Protect ainda não a conhece. O código é público neste repositório.

Requisitos: Android 7.0 (API 24) ou superior, num telemóvel ARM de 64 bits (`arm64-v8a`), o que inclui quase todos os telemóveis dos últimos anos.

## Tecnologias

| Parte | Tecnologia |
| --- | --- |
| UI | Kotlin 2.2, Jetpack Compose (componentes Material 3, sistema de design próprio), Navigation Compose, Coil |
| Core | Rust (edition 2024), `rusqlite` (SQLite incluído), `serde`, `thiserror` |
| Ponte | [UniFFI](https://mozilla.github.io/uniffi-rs/) 0.33 |
| Build | Android Gradle Plugin 9, `cargo-ndk` |
| Testes | `cargo test` (Rust), testes de UI do Compose no emulador, GitHub Actions |

## Estrutura do projeto

```
rise/
├── app/                   # App Android (Kotlin + Compose)
│   └── src/androidTest/   # testes de UI e o robô das capturas
├── rust/                  # crate rise-core
│   ├── data/              # catálogo de exercícios (JSON)
│   ├── migrations/        # esquema SQLite
│   └── src/               # modelo, db, regras, estatísticas, progresso, backup...
├── docs/screenshots/      # as imagens deste README
├── build-rust.ps1         # compila a biblioteca Rust e gera os bindings Kotlin
├── ui-tests.ps1           # corre os testes de UI no emulador
├── screenshots.ps1        # tira as capturas de ecrã no emulador
├── ROADMAP.md             # plano e progresso (inglês)
└── ROADMAP.pt.md          # plano e progresso (português)
```

## Desenvolvimento

Os scripts são para Windows (PowerShell). Para o telemóvel só se compila `arm64-v8a`, por isso testa num telemóvel físico. Para o emulador (testes de UI e capturas), o script também compila `x86_64` com `-Emulator`.

**Requisitos**

- [Android Studio](https://developer.android.com/studio) com o **NDK (Side by side)** e as **Command-line Tools** (SDK Manager > SDK Tools)
- [Rust](https://rustup.rs) com os alvos Android e o `cargo-ndk`:

```powershell
rustup target add aarch64-linux-android x86_64-linux-android
cargo install cargo-ndk
```

**Passos**

```powershell
git clone https://github.com/barrosw5/rise.git
cd rise
.\build-rust.ps1      # compila a biblioteca Rust e gera os bindings Kotlin
```

Depois abre a pasta no Android Studio e carrega em **Run** com o telemóvel ligado (depuração USB ativa). Depois de mudares o Rust, corre outra vez `.\build-rust.ps1`; se mudares só o Kotlin, basta Run.

**Testes**

```powershell
cd rust
cargo test            # regras e base de dados em Rust
cd ..
.\ui-tests.ps1        # testes de UI no emulador (arranca-o se for preciso)
```

Os testes de UI usam dados de demonstração (`DemoData.kt`) e nunca tocam nos dados do teu telemóvel.

**Capturas de ecrã**

```powershell
.\screenshots.ps1     # fotografa os ecrãs no emulador, em claro e escuro, em PT e EN
.\readme-images.ps1   # prepara as imagens deste README (o script anterior já a corre)
```

**APK de release assinado**

Põe o teu keystore em `~/.gradle/gradle.properties` (nunca o envies para o git), com barras normais no caminho e `rise` como alias da chave:

```properties
RISE_STORE_FILE=C:/caminho/para/o-teu-keystore.jks
RISE_STORE_PASSWORD=a-tua-palavra-passe
```

```powershell
.\gradlew.bat :app:assembleRelease
```

O APK fica em `app/build/outputs/apk/release/`.

## Privacidade

- Sem conta, sem servidor, sem análise de utilização. Os teus treinos, pesos e definições nunca saem do telemóvel.
- As imagens dos exercícios estão incluídas na app, por isso funcionam sem internet. A internet só é usada para saber se há uma versão nova e para a descarregar, quando pedes.
- A cópia de segurança automática do Android está desligada de propósito. A tua cópia de segurança é o ficheiro que exportas tu.

## Documentação

- [Roadmap](ROADMAP.pt.md)

## Créditos

- Dados dos exercícios do [free-exercise-db](https://github.com/yuhonas/free-exercise-db) (Unlicense). As imagens vêm do mesmo projeto e estão incluídas na app (`app/src/main/assets/exercises`, cerca de 100 MB), por isso aparecem logo e funcionam offline. Continua em aberto uma [questão sobre os direitos de autor](https://github.com/yuhonas/free-exercise-db/issues/13).

## Licença

[MIT](LICENSE)
