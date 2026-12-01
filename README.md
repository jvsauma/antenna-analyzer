# RF Antenna Analyzer

Aplicativo Android nativo em Kotlin para observar RSSI da rede Wi-Fi conectada, listar pontos de acesso próximos e registrar cortes angulares para visualizar um padrão de radiação 3D aproximado.

## O que está implementado

- Leitura da rede Wi-Fi associada com intervalo-alvo de **200 ms (5 Hz)** por coroutine; utiliza `WifiManager.getConnectionInfo()` e `ConnectivityManager.NetworkCallback` com `FLAG_INCLUDE_LOCATION_INFO` no Android 12+.
- Scanner de redes por `WifiManager.startScan()` e atualização pelo broadcast `SCAN_RESULTS_AVAILABLE_ACTION`.
- Seleção de BSSID alvo. O telefone precisa estar efetivamente associado a esse BSSID para a leitura contínua; o app não desconecta nem troca de rede automaticamente.
- Barra de sinal por faixas de RSSI, qualidade percentual equivalente, frequência, canal, BSSID e gráfico dos últimos 30 segundos.
- Coleta em coordenadas θ/φ: dez amostras separadas por 200 ms (aprox. 2 s), com registros individuais no CSV e média/faixa apresentada na tela.
- Visualização 3D por Canvas com malha colorida Jet, grade esférica, eixos, rotação X/Y, rotação Z com gesto de dois dedos e zoom por pinça.
- Extrapolação aproximada por revolução de um corte, ou combinação dos cortes E e H quando ambos foram medidos.
- Métricas aproximadas: direção de pico, RSSI de pico, HPBW nos cortes E/H, frente-costas e diretividade estimada por integração numérica da malha normalizada.
- Exportação e compartilhamento de CSV por Android Sharesheet.

## Limites físicos e de plataforma que devem ser conhecidos

1. **200 ms não é tempo real rígido.** O app agenda uma leitura a cada 200 ms enquanto está em primeiro plano. O escalonador do Android, o firmware e o chipset podem introduzir jitter, cache ou leituras repetidas. Não existe garantia de periodicidade exata.
2. **RSSI contínuo só da rede associada.** As APIs públicas do Android não fornecem uma série arbitrária de RSSI a 5 Hz para todos os APs descobertos. Para medir outro AP, selecione-o no Scanner e conecte o telefone a ele.
3. **`startScan()` é limitado pelo Android.** O sistema pode recusar ou atrasar solicitações; o app usa os resultados disponíveis em cache quando isso ocorrer. A opção de desenvolvedor *Wi-Fi scan throttling* pode ser desativada manualmente para testes locais, mas o app não altera essa configuração.
4. **Permissões e localização.** `ACCESS_FINE_LOCATION` é necessária para `startScan()` e `getScanResults()` também no Android 13–15. `NEARBY_WIFI_DEVICES` é solicitada a partir do Android 13 para os fluxos Wi-Fi aplicáveis. Em alguns aparelhos, o serviço de Localização do Android também precisa estar ligado para revelar SSID/BSSID e resultados de scan.
5. **RSSI não é ganho de antena calibrado.** A potência indicada depende do AP, controle de potência, distância, canal, largura de banda, orientação, polarização, multipercurso e ambiente. Para caracterização comparável, mantenha esses fatores fixos e faça medições repetidas. O valor de diretividade em dBi é uma estimativa numérica a partir de potência relativa normalizada, não uma medição certificada. O app lê o receptor Wi-Fi do próprio telefone; ele não transforma fisicamente o rádio interno em uma entrada RF para uma Bi-Quad/Patch. Para testar uma antena externa, o hardware receptor precisa oferecer conexão RF/antena compatível e expor seu RSSI ao Android, ou deve-se usar instrumentação RF apropriada.
6. **φ neste projeto é ângulo polar.** O valor varia de 0° a 180° a partir do eixo +Z. Essa convenção é explicitada na aba Diagrama 3D; não é a convenção de elevação geográfica de −90° a +90°.
7. **Extrapolação 3D é uma hipótese.** Com o corte E (θ=0°) e H (φ=90°), o app combina os perfis normalizados como aproximação. Com apenas um corte, assume simetria de revolução. Para uma esfera experimental mais confiável, colete uma grade completa de θ e φ.

## Requisitos de build

- JDK 17
- Android SDK Platform 35
- Android Build Tools 35.0.0
- Gradle 8.11.1 (baixado automaticamente pelo script `gradlew`)

O projeto fixa Android Gradle Plugin 8.9.3 e Kotlin Android Plugin 2.0.21. O `gradlew` incluído é um bootstrap shell/batch pequeno que baixa e executa a distribuição Gradle 8.11.1; ele não precisa de um `gradle-wrapper.jar` separado no repositório.

## Compilar localmente

### Linux / macOS

```bash
# Configure JAVA_HOME para um JDK 17 e ANDROID_HOME para o Android SDK.
chmod +x ./gradlew
./gradlew assembleDebug
```

### Windows (Prompt de Comando)

```bat
rem Configure JAVA_HOME e ANDROID_HOME antes de executar.
gradlew.bat assembleDebug
```

APK de debug gerado em:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Publicar no GitHub e baixar o APK gerado

1. Crie um repositório vazio no GitHub, por exemplo `rf-antenna-analyzer`.
2. Extraia este projeto, abra um terminal na pasta que contém `settings.gradle.kts` e execute:

   ```bash
   git init
   git add .
   git commit -m "Initial RF Antenna Analyzer app"
   git branch -M main
   git remote add origin https://github.com/SEU_USUARIO/rf-antenna-analyzer.git
   git push -u origin main
   ```

3. O workflow `.github/workflows/build-apk.yml` será iniciado automaticamente no `push` para `main`. Ele prepara JDK 17 e Android SDK, executa `./gradlew clean assembleDebug` e publica o APK como artifact.
4. No GitHub, abra **Actions**, selecione a execução mais recente de **Build Android APK** e baixe o artifact **RF-Antenna-Analyzer-debug-apk**.
5. Extraia o ZIP baixado. O arquivo será `app-debug.apk`. Transfira-o para o Android e permita a instalação de apps dessa origem, se solicitado.

O workflow também pode ser executado manualmente pela opção **Run workflow**. O artifact fica disponível por 30 dias.

## Como usar

1. Abra o app e conceda as permissões solicitadas. Para descobrir redes, mantenha o Wi-Fi ligado e, conforme o fabricante, o serviço de Localização ligado.
2. Em **Scanner**, toque em **Atualizar redes**. Toque no BSSID que deseja usar como alvo.
3. Conecte o Android à rede selecionada. Volte para **Sinal** e confirme o RSSI, frequência, canal e BSSID.
4. Em **Diagrama 3D**, selecione um plano e ajuste θ/φ. Para um corte E, mantenha θ=0° e varie φ. Para o corte H, mantenha φ=90° e varie θ.
5. Oriente a antena sob teste, aguarde a posição estabilizar e toque em **Registrar ponto — 10 amostras**. Repita para todos os ângulos desejados.
6. Toque em **Extrapolar para 3D por Revolução** para visualizar a superfície e atualizar a análise. Para uma aproximação mais representativa, registre ambos os cortes E e H ou uma grade esférica.
7. Toque em **Exportar / compartilhar CSV** para abrir o seletor de compartilhamento e enviar o arquivo a MATLAB, Excel ou armazenamento.

## Estrutura do projeto

```text
RF-Antenna-Analyzer/
├── .gitignore
├── .github/
│   └── workflows/
│       └── build-apk.yml
├── app/
│   ├── build.gradle.kts
│   ├── proguard-rules.pro
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/example/rfantennaanalyzer/
│       │   ├── MainActivity.kt
│       │   ├── data/
│       │   │   ├── CsvExporter.kt
│       │   │   ├── WifiModels.kt
│       │   │   └── WifiRepository.kt
│       │   ├── domain/
│       │   │   └── PatternAnalyzer.kt
│       │   └── ui/
│       │       ├── Pattern3DView.kt
│       │       ├── SignalBarView.kt
│       │       └── SignalHistoryView.kt
│       └── res/
│           ├── values/
│           │   ├── strings.xml
│           │   └── styles.xml
│           └── xml/
│               └── file_paths.xml
├── gradle/
│   └── wrapper/
│       └── gradle-wrapper.properties
├── build.gradle.kts
├── gradle.properties
├── gradlew
├── gradlew.bat
├── settings.gradle.kts
└── README.md
```

## CSV

O CSV contém as dez amostras individuais de cada ponto registrado, com cabeçalho:

```text
timestamp_ms,azimute_theta,elevacao_phi,ssid,bssid,frequencia_mhz,rssi_dbm,ganho_normalizado
```

`ganho_normalizado` é calculado na exportação como `10^((RSSI - RSSI_pico)/10)`, limitado ao intervalo 0–1. Ele representa potência recebida relativa no conjunto exportado; não é ganho absoluto da antena.
