# AirLace para Android · assinatura permanente

A partir da 2.1.1, instale o APK de release de `br.app.linkkeep`. Nas próximas versões, abra o novo APK e escolha **Atualizar**. Mantenha o aplicativo e os dados instalados. Se o Android recusar a atualização, confira o pacote e o certificado antes de qualquer remoção.

## Atualização para AirLace

As instalações oficiais do LinkKeep podem receber o AirLace como uma atualização normal. O identificador, certificado, perfis e pareamentos foram preservados. Não desinstale nem limpe os dados. No Windows, feche o programa antigo com **Sair** (não apenas minimize), execute `AirLace-Windows-x64.exe` e, se já usava o início automático, confirme a atualização da cópia. A tarefa e as preferências existentes são mantidas.

## Transição única das versões de teste

As versões de teste até a 2.1.0 usavam `br.app.wifilivresp` com certificado temporário. A edição nova fica ao lado delas, com outro identificador. As versões antigas aparecem como LinkKeep; a partir da 2.4.1, a edição oficial aparece como AirLace. O painel novo mostra a versão de distribuição instalada (2.1.1 ou posterior). Interrompa o monitoramento e o compartilhamento da edição antiga antes de usar a nova. Não apague a antiga enquanto estiver conferindo a migração.

Para copiar os ajustes usando o Windows, faça a transferência **antes de configurar ou parear a edição nova**.

1. Instale o APK novo e mantenha o antigo. Deixe o aparelho desbloqueado.
2. Conecte apenas esse aparelho ao seu computador confiável e autorize a depuração USB. Use o [ADB oficial do Android](https://developer.android.com/tools/releases/platform-tools). Se o ADB não estiver no PATH, salve **Migrar-AirLace.cmd** na mesma pasta de adb.exe.
3. Execute **Migrar-AirLace.cmd** e confirme **Importar** no Android. Confira o telefone, o intervalo e os aparelhos. Conceda as permissões do Android à edição nova, desligue a depuração USB quando terminar e ligue o monitoramento desejado.

A transferência usa o acesso de depuração da versão antiga e uma tela temporária na nova edição. Ela copia no próprio aparelho o telefone, a preventiva, o intervalo, o total de validações, a banda, a senha do grupo e as identidades de pareamento existentes. Histórico, logs, permissões, contadores de sessão e serviços ativos ficam de fora. Os dados passam em memória. O script não remove aplicativos nem envia arquivos de configuração ao computador. Um perfil Android secundário ou um firmware que bloqueie o acesso por ADB pode impedir a cópia.

Sem ADB, use a edição antiga para consultar os valores e configure a nova uma vez. Pareie novamente os receptores se não copiar as chaves. Nas versões posteriores da edição permanente, a migração deixa de ser necessária.

Veja o [guia de compartilhamento](PREVIA.md) e a [verificação de assinatura](BUILD-SECURITY.md).

## Atualizações a partir da 2.4.2

A atualização integrada está disponível em **Atualizações**. Para migrar da 2.4.1 para 2.4.2, ainda instale o APK oficial por cima (ou execute o novo EXE com a edição antiga encerrada). A partir daí, use a seção integrada. Confirme a instalação no sistema; Fire OS pode exigir permissão para fontes externas ou o uso de ADB. Veja [ATUALIZACOES.md](ATUALIZACOES.md).
