# Sonic Engine para Android

Engine básica de plataforma estilo Sonic usando os sprites fornecidos.

## Como usar pelo GitHub (recomendado)

1. Crie um repositório novo no GitHub
2. Faça upload de todos os arquivos desta pasta (ou descompacte o zip e faça push)
3. O arquivo `.github/workflows/build.yml` já está pronto
4. Vá na aba **Actions** do GitHub
5. Clique em **Build Android APK** → **Run workflow**
6. Quando terminar, baixe o APK na seção **Artifacts**

### Build local (Android Studio)

1. Abra a pasta no Android Studio
2. Deixe sincronizar o Gradle
3. Rode no emulador ou celular

## Controles

- Toque no lado **esquerdo** da tela → mover para a esquerda
- Toque no lado **direito** → mover para a direita
- Toque na **metade superior** → pular (quando estiver no chão)

## Estrutura

- `app/src/main/assets/sprites/` → 84 sprites do Sonic
- `app/src/main/assets/chunks/` → 54 chunks de nível (256x256)
- `GameView.kt` → lógica principal (física + animações + desenho)
- `.github/workflows/build.yml` → build automático de APK no GitHub

## Observações

- As animações estão agrupadas de forma aproximada (idle/run/jump). Você pode refinar olhando os frames.
- O projeto inclui o Gradle Wrapper (`gradlew`) pronto para CI.
- Para uma engine mais completa, o próximo passo é mapear melhor as animações e implementar colisão com tiles usando os chunks.

Divirta-se! 🦔
