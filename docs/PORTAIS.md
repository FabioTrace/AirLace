# Redes e portais

O monitoramento é independente do método de login. Autorize a rede atual no painel **Redes e portais**; são até 24 redes locais. O WiFiLivreSP permanece pré-autorizado com seu perfil integrado. Remover a autorização também remove o perfil salvo. O nome do Wi-Fi não comprova identidade do operador, portanto o aprendizado exige verificação do domínio HTTPS pelo usuário. O compartilhamento só começa após verificação de acesso pelo Network Wi-Fi escolhido, sem recorrer aos dados móveis.

## Aprendizado sob demanda

1. Conecte-se à rede que você está autorizado a utilizar. Autorize o monitoramento e compartilhamento somente se permitido.
2. Quando o portal estiver bloqueando o acesso, abra **Aprender acesso do portal**.
3. Confira o domínio, texto e campos apresentados. Confirme que autoriza a repetição do procedimento. Não informe credenciais de terceiros.
4. O aplicativo refaz a página no mesmo domínio HTTPS, confere o caminho e a impressão digital da estrutura/texto, envia os valores e confirma acesso externo por HTTPS. O perfil é salvo somente após confirmação.
5. Futuras autenticações usam a nova URL descoberta pela verificação da conexão, tokens e cookies novos e os valores autorizados. Sem gravação de requisições completas, navegador permanente ou envio de credenciais para outros domínios. Uma mudança de estrutura ou destino faz a operação falhar sem enviar os valores.

## Escopo inicial

Um formulário HTML POST de mesma origem HTTPS, sem scripts necessários ou controles interativos complexos. Até cinco campos textuais (texto, telefone, e-mail ou senha), campos ocultos renovados e um botão de envio. Sem execução de scripts, arquivos enviados, aceites automáticos de checkbox, CAPTCHAs, códigos temporários, pagamentos ou reprodução de navegação arbitrária. O aplicativo não contorna políticas ou exigências de acesso. Use o login do Android se o portal não for compatível. O reconhecimento de mudanças é conservador, não garante perceber alterações em termos hospedados fora da página.

O perfil não é renovado preventivamente enquanto a internet está funcionando; apenas o adaptador integrado mantém a opção anterior. O aplicativo respeita as pausas do servidor e os limites de tentativa. Uma falha de DNS isolada não dispara um login automático genérico.

## Privacidade

Perfil, telefone, senha DIRECT-LK e identidades privadas ficam nas preferências locais protegidas por AES-GCM e Android Keystore. As chaves criptográficas de armazenamento não são exportadas. Configurações antigas são migradas ao primeiro acesso; sem fallback para gravação em texto claro. O nome das redes é salvo localmente para reconhecer conexões. Não há sincronização de perfis, telemetria ou captura de páginas/credenciais em logs.

Portais novos não foram validados fisicamente nesta prévia. Caso falhe, remova somente o perfil e use a autenticação do Android. Não publique logs completos ou dados de autenticação.
