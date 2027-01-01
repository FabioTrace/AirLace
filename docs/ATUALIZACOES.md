# Atualizações integradas (2.4.2+)

## Uso

- Android e Fire TV: abra **Atualizações**, escolha o canal e **Verificar agora**. Prévia habilitada por padrão, pois o projeto ainda distribui prévias. O seletor compara versões numericamente (2.4.10 > 2.4.9) e ignora rascunhos; não usa o endpoint releases/latest, que exclui prévias.
- Verificação automática ao abrir, com limite de uma por dia; não há serviço de atualização permanente. No Android, a verificação automática requer conectividade adequada; use o botão manual quando o firmware não marcar a rede como validada. Nunca baixa automaticamente.
- Baixar e instalar: confira notas, versão e tamanho; cancele se necessário. No Android, permita instalação pelo AirLace quando solicitado, volte e confirme no instalador. O sistema pode impedir instalação em certos Fire OS; ADB é o caminho alternativo. Não desinstale.
- Windows: abra **Atualizações** para verificar, selecionar prévias ou desativar verificações. Após download autenticado, confirme o encerramento da edição anterior e a abertura da nova. Se usa início automático, confirme a substituição da cópia. A recepção e a pausa persistida não são alteradas durante a transferência.

## Contrato de publicação

O feed é https://api.github.com/repos/FabioTrace/AirLace/releases?per_page=30. Tags aceitas: airlace-vMAJOR.MINOR.PATCH e airlace-vMAJOR.MINOR.PATCH-preview (coerentes com prerelease). Cada versão posterior precisa de código Android crescente e dos três arquivos: APK oficial, EXE x64, AirLace-update.json. Publique o conjunto completo e não substitua binários de uma tag já publicada. O CI privado gera o envelope assinado; o repositório público recebe os mesmos bytes. Um SHA-256 sem assinatura não autentica o EXE. A publicação só deve ocorrer após os testes e a conferência da assinatura. Nenhum segredo de assinatura vai ao repositório público.

O envelope usa Base64 para payload JSON, assinatura RSA PKCS#1 v1.5 SHA-256 e certificado DER. Os clientes verificam o pin da identidade e a assinatura do payload bruto antes de aceitar versão/tag, hashes e tamanhos. APK: package manager confere certificado original, br.app.linkkeep, versão/code superior e ausência de debug; o Android verifica novamente na instalação. EXE: manifesto assinado, limite de tamanho, pasta protegida contra escrita não administrativa e nova verificação antes da execução; isso não é Authenticode. Downloads HTTPS com redirecionamentos restritos a hosts GitHub autorizados e limites de tamanho/tempo. Nenhuma atualização em segundo plano nem envio de credenciais.

## Validação e falhas

Testar seleção de versões (prévia/estável, ordem numérica e rascunhos), manifesto adulterado, certificado divergente, arquivo truncado/alterado, cancelamento, erro de rede, rollback e compatibilidade de assinatura. Em aparelhos reais, validar atualização sobre a 2.4.2 para a próxima prévia publicada; confirmar dados, pareamentos, pausa, início automático e retorno ao app. A 2.4.1 não contém o atualizador e precisa ser atualizada manualmente uma vez. Falta de manifesto, falha de rede ou divergência criptográfica não pode liberar instalação. Não desabilitar verificações para contornar incompatibilidade.

O CI também executa os verificadores Java e Go sobre o manifesto de produção efetivamente assinado e compara os dois arquivos. A aprovação desse teste é condição de publicação. No Windows, a edição nova espera o processo anterior encerrar e o arquivo é mantido em uma pasta protegida de Arquivos de Programas; sem início automático, utilize o novo caminho indicado, pois o EXE original em Downloads não é sobrescrito por segurança.

## Espelhamento para o repositório oficial

A publicação operacional gera uma prévia assinada e testa o manifesto real nos dois verificadores. Para habilitar a etapa automática de espelhamento, configure no repositório **privado** o secret AIRLACE_PUBLIC_TOKEN: um token fine-grained autorizado somente no repositório AirLace, com Contents e Workflows de leitura/escrita. Nunca envie o token pelo chat ou pelo código. Sem essa configuração, a release privada não fica disponível ao atualizador; o job registra a pendência. O mantenedor pode executar tools/mirror-public.py usando a sessão local autenticada do GitHub CLI, Python 3.11+, Git e OpenSSL, passando a origem, o commit e a tag. O script cria um commit público descendente da raiz limpa, preserva os bytes e verifica a assinatura. A release pública permanece como rascunho até os seis arquivos estarem íntegros; não sobrescreve arquivos publicados.
