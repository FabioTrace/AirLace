# Diagnóstico do AirLace

## Sequência recomendada para uma coleta única

1. Na tela principal do AirLace, abra **Diagnóstico de rede**.
2. Antes de iniciar, use **Detectar notificação do Android** e autorize acesso às notificações se quiser comprovar o instante do aviso. O acesso é opcional; não é necessário para observar `CAPTIVE_PORTAL`/`VALIDATED`. Revogue-o em Ajustes após o teste.
3. Digite a duração em minutos **definida para o seu teste** (1–180). Toque **Iniciar coleta**.
4. Conecte ao WiFiLivreSP. Não abra o portal nem o navegador. Bloqueie a tela no momento desejado. O registro continuará enquanto o Android mantiver o serviço ativo.
5. Observe se a notificação de login aparece e, se desejar, tente autenticar com o botão no AirLace. Não faça tentativas repetidas sem necessidade; o aplicativo mantém intervalos de segurança.
6. Encerre a coleta ou aguarde o fim do período. Toque em **Exportar log para Downloads** e escolha Downloads no seletor do Android.

## Como interpretar

As linhas começam com hora local e deslocamento `+Xms` desde o início. Exemplos sem dados reais:

- `ANDROID_CAPS captive=true validated=false`: o Android sinalizou portal cativo; não significa necessariamente que a notificação foi publicada.
- `CAPTIVE_NOTIFICATION event=POSTED`: o sistema publicou uma notificação de login, identificada com a permissão opcional.
- `CAPTIVE_NOTIFICATION event=EXISTING`: uma notificação compatível já estava visível quando o observador começou, sem determinar sua hora original.
- `HTTP_PROBE source=gstatic result=302 redirect=aruba_capture`: a tentativa HTTP foi redirecionada ao portal Aruba, sem gravar URL ou parâmetros.
- `AUTH_ATTEMPT trigger=automatic`: o AirLace tentou autenticar sem ação manual.
- `PORTAL_HTTP stage=hpe_post code=200`: o POST de login chegou ao servidor HPE e recebeu resposta HTTP.
- `AUTH_BACKOFF`: houve pausa de segurança após falha.
- `AUTH_VERIFIED external_access=true`: o cliente confirmou conectividade externa após a tentativa.
- `ANDROID_REVALIDATION requested=true`: o AirLace solicitou reavaliação ao Android; isso não garante a concessão de `VALIDATED`.

## Privacidade e limites

Sem gravação de texto das notificações, conteúdo de requisições/respostas, telefone, IP, MAC, SSID, senhas, cookies, tokens, URLs completas ou parâmetros do portal. O arquivo privado tem limite de 96 KiB; nenhuma informação é enviada automaticamente. A autorização de notificações tem escopo amplo no Android, mesmo que o código do AirLace só analise avisos do sistema; conceda-a somente se quiser e revogue depois.

O Android pode atrasar verificações e bloquear o recebimento de notificações por aplicativos externos; a ausência de `CAPTIVE_NOTIFICATION` não prova que a notificação não apareceu. Para investigar falhas nessa camada, um registro ADB curto do sistema é a etapa complementar, não um motivo para adicionar mais permissões.

## Recuperação

`RECOVERY_START` marca o início da janela de dois minutos. As linhas `PROBE_SUMMARY` mostram acesso externo e estado do sistema. Somente `AUTH_ATTEMPT` inicia uma tentativa. `AUTH_PENDING` indica envio concluído e acesso ainda sem confirmação. `AUTH_BACKOFF` mostra a pausa imposta aos envios. A comprovação do acesso depende de uma verificação de rede.
