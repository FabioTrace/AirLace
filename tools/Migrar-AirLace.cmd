@echo off
setlocal
title AirLace - migracao local
set "ADB=adb.exe"
if exist "%~dp0adb.exe" set "ADB=%~dp0adb.exe"
echo Mantenha a versao antiga instalada e o aparelho desbloqueado.
echo Use um unico aparelho conectado por ADB. Nenhuma configuracao sera salva no PC.
"%ADB%" get-state >nul 2>&1 || goto :fail
"%ADB%" shell run-as br.app.wifilivresp id >nul 2>&1 || goto :fail
"%ADB%" shell pm path br.app.linkkeep | findstr /b "package:" >nul || goto :fail
"%ADB%" shell am start -W -n br.app.linkkeep/br.app.wifilivresp.MigrationActivity || goto :fail
"%ADB%" shell "run-as br.app.wifilivresp cat shared_prefs/settings.xml 2>/dev/null | content write --uri content://br.app.linkkeep.migration/settings" || goto :fail
"%ADB%" shell "run-as br.app.wifilivresp cat shared_prefs/local_links.xml 2>/dev/null | content write --uri content://br.app.linkkeep.migration/links" || goto :fail
echo Confira a tela do aparelho e escolha Importar. Se nao aparecer, consulte o guia.
pause
exit /b 0
:fail
echo Confira o ADB, a autorizacao USB e a instalacao das duas edicoes. Nenhum app foi removido.
pause
exit /b 1
