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

Os ecrãs são escritos em **Kotlin + Jetpack Compose**; as regras e os dados (SQLite) vivem numa biblioteca **Rust** ligada ao Kotlin com **UniFFI**. Nasceu como projeto de aprendizagem, construído passo a passo (vê o [roadmap](ROADMAP.pt.md)).

## Funcionalidades

- **Catálogo de exercícios**: mais de 870 exercícios com pesquisa e filtros (músculo, equipamento, força, nível, mecânica, categoria). Arrasta para ver as imagens, lê as instruções e cria os teus próprios exercícios com as tuas fotos.
- **Treinos**: cria os teus, marca favoritos e abre um para ver o que tem (séries, repetições e último peso) antes de começar.
- **Um exercício de cada vez**: o treino mostra a série em que estás (2/3) e um só botão grande para a acabar, e passa depois ao exercício seguinte.
- **Temporizador de descanso**: um anel que desce em tempo real com um botão +30 s, e uma notificação quando o descanso acaba, mesmo com o telemóvel bloqueado.
- **Valores inteligentes**: cada série começa com o que fizeste da última vez; uma sugestão de progressão diz quando subir o peso; as séries de aquecimento ficam fora dos recordes.
- **Últimos treinos**: revê todas as séries que fizeste e repete um treino com um toque.
- **Estatísticas**: recordes pessoais, 1RM estimado, progresso por exercício, calendário de dias treinados, volume semanal, séries por grupo muscular e peso corporal ao longo do tempo.
- **Os teus dados são teus**: exporta tudo para um ficheiro JSON e importa de volta. A importação é validada antes de substituir seja o que for.
- **Temas**: claro, escuro ou do sistema, cinco cores de destaque incluindo um modo preto e branco.
- **Dois idiomas**: português europeu e inglês, incluindo os nomes e as instruções dos exercícios.

## Instalação

1. Abre a [última release](https://github.com/barrosw5/rise/releases/latest) e descarrega o `rise-<versão>.apk`.
2. No telemóvel, permite instalar apps a partir do navegador ou do gestor de ficheiros quando o Android perguntar ("instalar apps desconhecidas").
3. Abre o APK e toca em **Instalar**. Para atualizar, instala o APK novo por cima do antigo: os teus dados mantêm-se.
4. Se o Google Play Protect avisar que a app é desconhecida ou não foi analisada, toca em **Mais detalhes → Instalar mesmo assim**. A app não está na Play Store, por isso o Play Protect ainda não a conhece. O código é público neste repositório.

Requisitos: Android 7.0 (API 24) ou superior, num telemóvel ARM de 64 bits (`arm64-v8a`), o que inclui quase todos os telemóveis dos últimos anos.

## Como funciona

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

- O **Compose** só desenha. Os **ViewModels** guardam o estado de cada ecrã. O **Rust** é dono das regras e da base de dados; o Kotlin nunca escreve SQL e o Rust não sabe nada de ecrãs.
- O temporizador de descanso guarda *quando acaba*, não um contador, por isso continua certo se a app for fechada. Um alarme envia a notificação.

## Tecnologias

| Parte | Tecnologia |
| --- | --- |
| UI | Kotlin 2.2, Jetpack Compose (componentes Material 3, sistema de design próprio), Navigation Compose, Coil |
| Core | Rust (edition 2024), `rusqlite` (SQLite incluído), `serde`, `thiserror` |
| Ponte | [UniFFI](https://mozilla.github.io/uniffi-rs/) 0.33 |
| Build | Android Gradle Plugin 9, `cargo-ndk` |

## Estrutura do projeto

```
rise/
├── app/               # App Android (Kotlin + Compose)
├── rust/              # crate rise-core
│   ├── data/          # catálogo de exercícios (JSON)
│   ├── migrations/    # esquema SQLite
│   └── src/           # modelo, db, regras, estatísticas, progresso, backup...
├── build-rust.ps1     # compila a biblioteca Rust e gera os bindings Kotlin
├── ROADMAP.md         # plano e progresso (inglês)
└── ROADMAP.pt.md      # plano e progresso (português)
```

## Compilar a partir do código

O script de build é para Windows (PowerShell). Só se compila `arm64-v8a`, por isso testa num telemóvel físico.

**Requisitos**

- [Android Studio](https://developer.android.com/studio) com o **NDK (Side by side)** e as **Command-line Tools** (SDK Manager > SDK Tools)
- [Rust](https://rustup.rs) com o alvo Android e o `cargo-ndk`:

```powershell
rustup target add aarch64-linux-android
cargo install cargo-ndk
```

**Passos**

```powershell
git clone https://github.com/barrosw5/rise.git
cd rise
.\build-rust.ps1      # compila a biblioteca Rust e gera os bindings Kotlin
```

Depois abre a pasta no Android Studio e carrega em **Run** com o telemóvel ligado (depuração USB ativa). Depois de mudares o Rust, corre outra vez `.\build-rust.ps1`; se mudares só o Kotlin, basta Run.

**Testes** (regras e base de dados em Rust):

```powershell
cd rust
cargo test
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
- As imagens dos exercícios são descarregadas na primeira vez que abres um exercício e ficam em cache; tudo o resto funciona sem internet.
- A cópia de segurança automática do Android está desligada de propósito. A tua cópia de segurança é o ficheiro que exportas tu.

## Créditos

- Dados dos exercícios do [free-exercise-db](https://github.com/yuhonas/free-exercise-db) (Unlicense). As imagens vêm do mesmo projeto e estão incluídas na app (`app/src/main/assets/exercises`, cerca de 100 MB), por isso aparecem logo e funcionam offline. Continua em aberto uma [questão sobre os direitos de autor](https://github.com/yuhonas/free-exercise-db/issues/13).

## Licença

[MIT](LICENSE)
