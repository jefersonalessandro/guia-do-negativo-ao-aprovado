# Calcula Corrida

App Android de uso pessoal que lê as ofertas de corrida na tela e mostra, num card por cima do app:

- **R$/km** e **R$/hora** (contando a busca até o passageiro, se você quiser)
- **semáforo**: verde (bateu a meta), amarelo (chegou a 85% dela), vermelho (abaixo)
- nota do passageiro, R$/min e **lucro líquido** (descontando combustível e outros custos)
- histórico das ofertas, aviso por voz e vibração

Aplicativos: **InDrive** e **Uber** (beta).

Tudo roda no celular. O app não usa internet, não manda dados para lugar nenhum e **nunca toca na tela**:
não aceita nem recusa corridas.

## Como funciona

1. Um serviço de **acessibilidade** percebe quando o InDrive ou a Uber estão abertos.
2. Na tela de oferta, ele tira um print (`takeScreenshot`, Android 11+) e lê o texto com o
   **ML Kit**, que roda dentro do celular.
3. No InDrive, o valor vem do botão "Aceitar por R$ …". A busca é o balão **azul** do mapa e a
   viagem é o balão **verde**; a distância "~621 m" do painel confirma qual é a busca.
4. O cálculo usa as metas que você definiu, e o card aparece por alguns segundos.

## Instalar

1. No celular, abra a página **Releases** deste repositório e baixe o `CalculaCorrida-….apk`
   mais recente.
2. Instale. Se o Android pedir, permita instalar apps dessa fonte.
3. Abra o app e toque em **Ativar** em Acessibilidade. Ative o "Calcula Corrida".
   - Se aparecer **"Configuração restrita"**: vá em Informações do app → ⋮ (três pontinhos) →
     **Permitir configurações restritas**, e tente de novo.
4. Toque em **Liberar** na bateria. No Xiaomi, ative também a **Inicialização automática**.
5. Toque em **Testar card** para ver como fica.

## Código

- `app/src/main/java/br/corridas/calc/core/`: leitura das ofertas e cálculos (Kotlin puro, com testes)
- `RideReaderService.kt`: serviço de acessibilidade, print e leitura do texto
- `OverlayCard.kt`: o card na tela
- `MainActivity.kt`: tela de configurações e histórico

O APK é compilado pelo GitHub Actions (`.github/workflows/calculadora-corridas.yml`) a cada
mudança nesta pasta e publicado em Releases.
