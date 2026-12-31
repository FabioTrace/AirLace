# Segurança e privacidade

Não envie dados pessoais, números de telefone, IPs de dispositivos reais, identificadores de hardware, caminhos locais de usuários, logs ADB completos, arquivos HAR, capturas privadas, chaves, senhas, tokens ou configurações de VPN ao GitHub.

Para reportar um problema, use um exemplo mínimo e anonimizado. Remova credenciais, parâmetros de URLs, informações de contas e identificadores antes de compartilhar. Se houver uma vulnerabilidade, utilize um canal privado de reporte disponível ao mantenedor. Não publique detalhes de exploração ou material sensível em issues.

## Distribuição

A edição Android é assinada pelo CI em uma etapa separada. A impressão digital do certificado em `signing/android-cert.sha256` é pública; a chave e sua senha são privadas. Nunca substitua a identidade da edição oficial sem um plano de migração.

## Contribuições

Execute `python3 tools/check-public-tree.py` antes de enviar alterações. O verificador examina nomes de arquivos e alguns padrões de credenciais; não substitui revisão humana de conteúdo, imagens ou histórico. Os arquivos de diagnóstico e capturas devem ficar em pastas locais ignoradas pelo Git.
