# Jogoteca

Launcher de jogos para Android, sem substituir a tela inicial. Jogoteca 0.3.0 em Kotlin com Views nativas do Android, licenciado sob MIT. Sem Compose ou bibliotecas extras no APK além da biblioteca padrão do Kotlin.

- Mostra jogos instalados que o Android identifica como jogos.
- Inclui manualmente apps que não vieram marcados como jogos, inclusive emuladores.
- Abre o app original. A aba Recentes conta só jogos abertos pela Jogoteca.
- Favoritos, ocultos e recentes ficam no aparelho. Sem conta, anúncios, leitura do histórico de outros apps ou serviços de acessibilidade.
- Remover da biblioteca (toque prolongado no jogo) não desinstala o app.

## Testar e compilar

Pré-requisitos: JDK 17, Gradle 8.11.1 e SDK Android 35. Também é possível abrir a pasta no Android Studio em um ambiente com esses componentes.

```sh
bash tests/run.sh
gradle :app:assembleDebug :app:lintDebug
```

O APK de teste sai em `app/build/outputs/apk/debug/app-debug.apk`. A prévia usa o pacote `br.com.limalabs.jogoteca.nexttest` para instalar lado a lado com a anterior, sem apagar seus dados. A versão mínima do projeto é Android 10 (API 29). Há workflow de build para uso quando o projeto estiver em um repositório GitHub.

## Privacidade e limites

O manifesto consulta apenas atividades visíveis com `MAIN` + `LAUNCHER`; não pede `QUERY_ALL_PACKAGES` nem usa dados da biblioteca para acessar serviços externos. As prévias também não declaram `INTERNET`. A detecção automática depende da categoria publicada pelo app e se limita àquilo que o Android torna visível ao perfil atual. Preferências locais `SharedPreferences`; não coletamos tempo de tela e não alteramos configurações de jogos ou desempenho do sistema.

## Atualizações da edição GitHub

A edição oficial `br.com.limalabs.jogoteca.app` consulta o GitHub **somente** pelo botão **Mais opções → Verificar atualização**, sem enviar a biblioteca. Só baixa após confirmação e só oferece ao instalador do Android APK da mesma assinatura, mesmo pacote e com código de versão maior. Não há atualização silenciosa. Prévias não consultam o GitHub nem instalam APKs.

O canal oficial requer a primeira release assinada: mantenha a mesma chave protegida fora do código-fonte, o mesmo ID de pacote, `versionCode` crescente e publique uma release estável `app-vX.Y.Z` com o asset `Jogoteca.apk`. Use um ambiente GitHub protegido ou assinatura offline; nunca coloque chaves ou senhas no repositório. Antes de publicar, confira o APK com `apksigner verify --print-certs`, e faça o teste de atualização com dois APKs de versões consecutivas assinados com a mesma chave. As prévias antigas não são substituídas por esse canal.

O pacote novo não substitui `br.com.limalabs.jogoteca.stable`, da 0.2.2. A primeira instalação do novo canal não importa dados antigos. A tag `app-v0.3.0` é ignorada pelo atualizador antigo. Veja [como configurar e assinar](docs/assinatura-github.md).

## Validação

Os testes da biblioteca cobrem detecção, inclusão manual, favoritos, recentes, busca sem acentos, itens ocultos e duplicatas. O pipeline também instala o APK de teste em Android 15, exercita os fluxos principais com jogos fictícios e publica capturas reais da interface.
