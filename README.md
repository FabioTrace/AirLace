# AirLace

Anteriormente LinkKeep. Acesso contínuo à internet.

<img src="docs/branding/airlace-icon.webp" alt="Ícone AirLace" width="128">

Autenticação, monitoramento e compartilhamento de internet por Wi-Fi, sem root. O AirLace monitora redes Wi-Fi explicitamente autorizadas, mantém o perfil integrado WiFiLivreSP (Aruba/HPE), aprende formulários HTTPS simples sob demanda e oferece um túnel local WireGuard para receptores autorizados.

## Versão 2.4.2 — prévia

A prévia 2.4.2 somente deve ser utilizada a partir da publicação assinada na seção **Releases** do repositório. Use os arquivos oficiais:

| Plataforma | Arquivo |
|---|---|
| Android / Fire TV (ARM) | `AirLace-v2.4.2-release.apk` |
| Windows 10 / 11 x64 | `AirLace-Windows-x64.exe` |
| Verificação de integridade | `SHA256SUMS.txt` e `AirLace-update.json` |
| Migração opcional de versões antigas | `Migrar-AirLace.cmd` |

O APK de distribuição conserva o pacote `br.app.linkkeep` e o certificado permanente. Para atualizar uma instalação oficial, instale por cima sem desinstalar. Atualize primeiro o transmissor, depois os receptores. Não substitua a edição oficial por um build debug.

### Requisitos e conexão

- **Transmissor:** Android 10 ou superior, ARM64, Wi-Fi Direct e suporte à conexão simultânea à rede de origem. Autorize a rede em **Redes e portais**, ative o monitoramento e ligue **Compartilhar internet**. Para WiFiLivreSP, configure seu próprio telefone de cadastro.
- **Android receptor:** Android 8 ou superior em ARM. Entre na rede DIRECT-LK, abra o AirLace e permita a VPN local.
- **Fire TV:** Fire OS 7 compatível com o aplicativo e autorização de VPN. Entre na DIRECT-LK e abra o AirLace.
- **Windows:** entre na DIRECT-LK e execute o receptor com permissão de administrador. A inicialização automática é opcional. Encerre a edição anterior pelo botão **Sair** e abra o novo EXE; se já utilizava a inicialização automática, confirme a atualização da cópia.

A primeira configuração registra a identidade do transmissor. As reconexões seguintes são automáticas; **Parar** ou **Desconectar** desativa a recepção até sua reativação. Use uma senha exclusiva para a DIRECT-LK e compartilhe somente com autorização do responsável pela rede.

Consulte o [guia de conexão](docs/PREVIA.md), o [guia de instalação e migração](docs/INSTALACAO.md) e as [instruções de verificação da assinatura](docs/BUILD-SECURITY.md).

## Redes e portais

Acesse **Redes e portais** para autorizar o Wi-Fi atual. Redes já liberadas funcionam sem cadastro. Para um portal novo, quando estiver bloqueado, escolha **Aprender acesso do portal**: confira o domínio HTTPS e o formulário, informe apenas seus próprios dados, leia as condições e confirme. O perfil só é gravado após confirmação de internet. Na próxima perda de acesso, o aplicativo busca a página novamente e usa os campos salvos com tokens novos. Nenhuma captura HAR, cookie de sessão ou página completa fica gravada.

O aprendizado inicial suporta um único formulário POST HTTPS, de mesma origem, sem JavaScript necessário, com campos simples. Não automatiza CAPTCHA, OTP, pagamento, checkbox de aceite ou fluxos em múltiplas páginas; se o domínio, caminho ou formulário mudar, configure novamente. O modo preventivo periódico continua exclusivo do perfil integrado WiFiLivreSP. Leia [limitações e privacidade](docs/PORTAIS.md).

## Recursos

- Monitoramento do portal por eventos de rede e verificações adaptativas, com revalidação preventiva opcional.
- Reconexão automática ao transmissor confiável, sem comparação de códigos ou aprovação a cada conexão.
- Encaminhamento de TCP e UDP IPv4 pela rede Wi-Fi validada. Não usa dados móveis do transmissor para encaminhar tráfego.
- Até oito receptores registrados, gerenciamento e revogação de acessos.
- Diagnóstico de rede temporário, local e opcional, com exportação manual.
- Botão de parada na notificação; solicitação opcional de isenção de otimização de bateria pelo diálogo do Android.
- Sem SDKs de publicidade, analytics ou telemetria.

## Segurança, privacidade e limitações

O perfil do portal implementado não representa compatibilidade com todos os portais cativos. Use somente os seus próprios dados de cadastro e respeite as regras da rede. A senha do grupo controla o acesso inicial; o primeiro pareamento usa confiança no primeiro contato (TOFU). Verifique a rede antes de aceitar uma troca de transmissor. A revogação de uma chave não impede que alguém que conheça a senha registre outra chave.

Telefone, credenciais de portais, chaves privadas do túnel e senha do grupo são protegidos pelo Android Keystore/AES-GCM no dispositivo; não há upload automático de diagnósticos. O aplicativo não oferece anonimato nem substitui HTTPS. O túnel não encaminha IPv6, ICMP, multicast ou descoberta de dispositivos na LAN. O receptor Windows mantém outras rotas locais e IPv6. Outra VPN pode interromper a recepção.

Os serviços em segundo plano dependem do firmware, das permissões e das políticas de energia. O compartilhamento pode depender da banda e da coexistência de Wi-Fi e Wi-Fi Direct. O CI exige compilação, testes, lint e assinatura antes de publicar a prévia 2.4.2; o comportamento nos aparelhos físicos e em novos portais ainda precisa de validação. O executável Windows não possui assinatura Authenticode.

Não publique arquivos de diagnóstico brutos, capturas de tela pessoais, configurações de VPN, senhas, números de telefone, identificadores ou chaves. Veja [SECURITY.md](SECURITY.md) e o [guia de diagnóstico](docs/DIAGNOSTICO.md).

## Desenvolvimento

O código usa Java 17, Gradle 8.9, Android SDK 35 (targetSdk 34), NDK Linux e Go 1.25. O fluxo de CI está em `.github/workflows/airlace.yml`. Em Linux x86-64 com Android SDK e NDK configurados:

```sh
python3 tools/check-public-tree.py
python3 tools/check-brand.py
(cd tunnel && go test -mod=readonly -timeout 30s ./...)
bash tunnel/build.sh
bash tools/notices.sh
gradle :app:testReleaseUnitTest :app:assembleRelease :app:lintRelease
```

Os componentes nativos usam [wireguard-go](https://git.zx2c4.com/wireguard-go/) e [gVisor](https://gvisor.dev/). Os avisos das dependências acompanham os artefatos. A chave de distribuição nunca deve ser incluída nos fontes. Builds de desenvolvimento não substituem a edição assinada oficial.

## Atualizações integradas

A partir da 2.4.2, abra **Atualizações** no Android, Fire TV ou Windows. As prévias são incluídas por padrão; desative a opção para receber apenas versões estáveis. O aplicativo consulta as releases públicas do AirLace, verifica o manifesto assinado e confirma o tamanho e o SHA-256 do arquivo. No Android/TV, confere também pacote, código de versão e certificado do APK e pede confirmação no instalador do sistema. No Windows, baixa em um diretório protegido e pede confirmação antes de abrir a nova edição. Veja [ATUALIZACOES.md](docs/ATUALIZACOES.md). A primeira instalação da 2.4.2 ainda exige atualizar pelo método anterior.
