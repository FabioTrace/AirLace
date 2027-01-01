# Assinatura do AirLace

O pacote de distribuição é `br.app.linkkeep`. A primeira versão desta série foi 2.1.1 (código 14); a prévia 2.4.2 usa o código 19. Para publicar outra versão, parta desta série, aumente o versionCode e atualize o versionName. Preserve o identificador, o certificado e os dados do aplicativo. O nome comercial mudou de LinkKeep para AirLace; o alias do Keystore, as preferências, o SSID DIRECT-LK e a identidade do receptor Windows foram mantidos. O namespace Java permanece compatível com os métodos JNI. Builds locais de desenvolvimento usam o sufixo .dev.

A identidade de distribuição é RSA de 4096 bits, alias linkkeep. A impressão digital pública SHA-256 do certificado está em [signing/android-cert.sha256](../signing/android-cert.sha256). O arquivo SHA256SUMS.txt de cada publicação verifica os pacotes individuais e muda a cada compilação.

O CI compila sem acesso à chave no Gradle. Uma tarefa independente verifica o certificado, alinha e assina o APK com apksigner e confere a assinatura final, o pacote e a versão. Apenas o passo de assinatura recebe os segredos LINKKEEP_RELEASE_P12 e LINKKEEP_RELEASE_PASSWORD do GitHub Actions. O CI interrompe a publicação se um deles faltar ou se o certificado for diferente. Os arquivos temporários de assinatura são removidos ao sair. Nunca envie arquivos de chave ou senhas para o código, logs, anexos de release ou artefatos.

Proteja o acesso de escrita ao repositório e revise mudanças de workflows e scripts de assinatura. Os segredos são a única cópia operacional. Não os exclua ou substitua e não remova o repositório. A perda de qualquer um deles pode inviabilizar a próxima atualização. A assinatura estável não garante a ausência de alertas do Play Protect.

## Verificar o APK

Use o Android SDK Build Tools e compare o SHA-256 do certificado com o arquivo acima.

```sh
apksigner verify --verbose --print-certs AirLace-v2.4.2-release.apk
```

## Segurança do compartilhamento

O transmissor usa o serviço de dispositivo conectado e solicita dispositivos próximos no Android 13 ou superior para criar o grupo Wi-Fi Direct. O receptor usa um serviço de VPN do Android após consentimento do usuário. Cada instalação gera as próprias chaves com X25519. A primeira conexão registra o receptor da rede local e fixa a chave pública do transmissor automaticamente. Faça a configuração inicial na rede correta. A senha do Wi-Fi controla a entrada de novos clientes. Use os perfis somente em equipamentos confiáveis e apague cópias de transporte. A VPN local não substitui o uso de HTTPS na internet.

A senha do grupo permanece entre execuções. A revogação remove a chave WireGuard do receptor, mas um aparelho que já conhece a senha pode continuar associado à rede local. A implantação não inclui auditoria externa nem garantia de isolamento entre clientes de Wi-Fi Direct.

O receptor x64 usa a biblioteca oficial do WireGuard para Windows e incorpora o WireGuardNT 1.1 com SHA-256 conferido no build. A chave fica protegida pela DPAPI do usuário que executa o programa. O cliente tenta descobrir o transmissor apenas no gateway ou servidor DHCP privado do Wi-Fi. O receptor verifica a chave pública salva antes de reconectar. A opção de início com o Windows registra uma tarefa interativa elevada na conta atual. A confirmação de administrador é necessária para criar o adaptador. O programa deixa de encaminhar ao fechar, sem bloquear o uso de outras rotas. O executável da prévia não é assinado com Authenticode.

O QR de Wi-Fi contém a senha compartilhada. Evite expor a tela a terceiros. A autorização de acesso à internet é independente da associação ao Wi-Fi. A exportação manual de um perfil é opcional.

## Perfis e segredos locais

AES-GCM usa nonce aleatório e dados autenticados que vinculam cada valor ao seu escopo. Android Keystore guarda a chave; erro de leitura não gera automaticamente uma nova identidade. A migração grava o envelope protegido antes de usar o valor legado. As configurações e pares de chaves são preservados, mas não há garantia de leitura em firmwares com Keystore defeituoso. Não desinstale a edição oficial. Consulte PORTAIS.md.

## Manifesto assinado de atualização

O CI assina AirLace-update.json com RSA/SHA-256 e a mesma identidade permanente em uma etapa separada. O envelope contém o payload em Base64, a assinatura e o certificado DER; o payload assinado vincula a versão, o código Android, a tag (inclusive -preview), as notas e os hashes/tamanhos do APK e EXE. Android e Windows fixam o SHA-256 do certificado. O script usa a chave decifrada somente em memória. O manifesto assinado e os binários devem ser copiados integralmente à release pública. O SHA256SUMS.txt sozinho não autentica a origem. A verificação do manifesto não substitui Authenticode nem a verificação do APK pelo Android. Não altere o pin nem reutilize o código de versão.
