package br.app.wifilivresp;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;

import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.text.method.DigitsKeyListener;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Compact, single-screen AirLace dashboard. No WebView or third-party UI dependencies. */
public final class MainActivity extends Activity {
    private static final int BG = Color.rgb(11, 19, 32);
    private static final int SURFACE = Color.rgb(20, 32, 49);
    private static final int SURFACE_RAISED = Color.rgb(24, 39, 59);
    private static final int STROKE = Color.rgb(45, 64, 88);
    private static final int WHITE = Color.rgb(244, 248, 255);
    private static final int MUTED = Color.rgb(165, 186, 207);
    private static final int ACCENT = Color.rgb(38, 221, 195);
    private static final int BLUE = Color.rgb(63, 166, 241);
    private static final int ORANGE = Color.rgb(255, 191, 98);

    private Switch monitoring, preventive;
    private EditText phone;
    private TextView phaseTitle, phaseDetails, phaseDot, eventSummary, totalText;
    private TextView validCount, attemptCount, failureCount;
    private TextView historyToggle, intervalLink;
    private LinearLayout historyList;
    private ProgressBar busyIndicator;
    private Button authenticate, updatesButton;
    private LinearLayout diagnosticContents;
    private TextView diagnosticStatus, notificationAccessStatus, diagnosticHeading;
    private EditText diagnosticMinutes;
    private Button diagnosticToggle;
    private boolean diagnosticExpanded;
    private static final int EXPORT_DIAGNOSTIC = 91;
    private static final int BATTERY_CONSENT = 92;
    private static final int INTRO_LOCATION = 93;
    private static final int INTRO_NOTIFICATIONS = 94;
    private boolean onboardingFlow;
    private boolean syncingSwitch, permissionPending, pendingManual, historyExpanded;
    private String lastHistory = null;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateDashboard();
            handler.postDelayed(this, 2500L);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (LinkActivity.television(this)) {
            startActivity(new Intent(this, LinkActivity.class));
            finish();
            return;
        }
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(0);

        ScrollView scroller = new ScrollView(this);
        scroller.setFillViewport(false);
        scroller.setVerticalScrollBarEnabled(false);
        scroller.setBackgroundColor(BG);
        scroller.setFitsSystemWindows(true);
        LinearLayout canvas = column();
        canvas.setPadding(dp(16), dp(11), dp(16), dp(18));
        scroller.addView(canvas);
        setContentView(scroller);

        buildHeader(canvas);
        updatesButton=outlineButton("Atualizações");
        canvas.addView(updatesButton,new LinearLayout.LayoutParams(-1,dp(42)));
        space(canvas, 12);
        buildControls(canvas);
        space(canvas, 12);
        buildSharing(canvas);
        space(canvas, 10);
        buildStatus(canvas);
        space(canvas, 11);
        buildStats(canvas);
        space(canvas, 11);
        buildHistory(canvas);
        space(canvas, 10);
        buildDiagnostics(canvas);
        space(canvas, 10);
        buildFooter(canvas);
        updateDashboard();
        // An explanation precedes Android's system dialogs. Never request the broad
        // NotificationListener access until a diagnostic is explicitly started.
        if(state==null && !SettingsStore.enabled(this) && LinkCore.data(this).getBoolean("auto_receive",false))openReceiver();
        else handler.post(this::offerInitialPermissions);
    }

    private void buildHeader(LinearLayout root) {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.airlace_icon);
        logo.setContentDescription("Ícone AirLace");
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        line.addView(logo, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout names = column();
        names.setPadding(dp(10), 0, 0, 0);
        line.addView(names, new LinearLayout.LayoutParams(0, -2, 1f));
        text(names, "AirLace", 22, WHITE, true);
        text(names, "Conectividade · acesso · compartilhamento", 11, MUTED, false);
        TextView version = text(line, "v"+UpdateChecks.version(this), 11, MUTED, true);
        version.setGravity(Gravity.CENTER);
        version.setPadding(dp(10), dp(6), dp(10), dp(6));
        version.setBackground(background(SURFACE, 11, STROKE));
        root.addView(line);
    }

    private void buildControls(LinearLayout root) {
        LinearLayout panel = card(root, 13);
        monitoring = addSwitchRow(panel, "Monitoramento", "Verificar e recuperar a conexão", SettingsStore.enabled(this));
        divider(panel, 11);
        preventive = addSwitchRow(panel, "Validação preventiva", "Somente WiFiLivreSP", SettingsStore.preventive(this));
        divider(panel, 12);

        LinearLayout fieldLabel = row();
        fieldLabel.setGravity(Gravity.CENTER_VERTICAL);
        text(fieldLabel, "Telefone · WiFiLivreSP", 13, WHITE, true);
        fieldLabel.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        text(fieldLabel, "11 dígitos", 11, MUTED, false);
        panel.addView(fieldLabel);
        space(panel, 8);

        LinearLayout inputLine = row();
        inputLine.setGravity(Gravity.CENTER_VERTICAL);
        phone = new EditText(this);
        phone.setSingleLine(true);
        phone.setInputType(InputType.TYPE_CLASS_NUMBER);
        phone.setKeyListener(DigitsKeyListener.getInstance("0123456789"));
        phone.setFilters(new InputFilter[]{new InputFilter.LengthFilter(11)});
        phone.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        phone.setTextColor(WHITE);
        phone.setHintTextColor(Color.rgb(116, 147, 180));
        phone.setHint("DDD + número");
        phone.setPadding(dp(12), 0, dp(12), 0);
        phone.setBackground(background(Color.rgb(15, 27, 45), 10, STROKE));
        phone.setText(SettingsStore.phone(this));
        phone.setContentDescription("Telefone usado no registro de rede, 11 dígitos");
        inputLine.addView(phone, new LinearLayout.LayoutParams(0, dp(44), 1f));
        spaceHorizontal(inputLine, 8);
        Button save = outlineButton("Salvar");
        inputLine.addView(save, new LinearLayout.LayoutParams(dp(83), dp(44)));
        save.setOnClickListener(v -> savePhone(true));
        panel.addView(inputLine);
        space(panel, 10);
        Button networks = outlineButton("Redes e portais");
        panel.addView(networks, new LinearLayout.LayoutParams(-1,dp(42)));
        networks.setOnClickListener(v -> startActivity(new Intent(this,PortalProfilesActivity.class)));

        monitoring.setOnCheckedChangeListener((view, active) -> {
            if (syncingSwitch) return;
            if (active) requestStart(false);
            else requestStop();
        });
        preventive.setOnCheckedChangeListener((view, active) -> {
            if (syncingSwitch) return;
            SettingsStore.preventive(this, active);
            reschedulePreventive();
            Toast.makeText(this, active ? "Validação preventiva ativada" : "Validação preventiva desativada", Toast.LENGTH_SHORT).show();
        });
    }

    private Switch addSwitchRow(LinearLayout panel, String title, String subtitle, boolean checked) {
        return addSwitchRow(panel,title,subtitle,checked,false);
    }
    private Switch addSwitchRow(LinearLayout panel,String title,String subtitle,boolean checked,boolean sharingRow) {
        LinearLayout row = row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout captions = column();
        row.addView(captions, new LinearLayout.LayoutParams(0, -2, 1f));
        text(captions, title, 15, WHITE, true);
        TextView hint = text(captions, subtitle == null ? intervalLabel() : subtitle, 11,
                subtitle == null ? ACCENT : MUTED, false);
        if (subtitle == null) {
            intervalLink = hint;
            captions.setGravity(Gravity.CENTER_VERTICAL);
            captions.getLayoutParams().height = dp(49);
            captions.setOnClickListener(v -> editInterval());
        }
        if(sharingRow)shareState=hint;
        hint.setMaxLines(1);
        hint.setEllipsize(TextUtils.TruncateAt.END);
        Switch toggle = new Switch(this);
        toggle.setChecked(checked);
        toggle.setThumbTintList(ColorStateList.valueOf(WHITE));
        toggle.setTrackTintList(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{ACCENT, Color.rgb(81, 97, 118)}));
        toggle.setContentDescription(title);
        toggle.setPadding(dp(9), 0, 0, 0);
        row.addView(toggle);
        panel.addView(row, new LinearLayout.LayoutParams(-1, dp(49)));
        return toggle;
    }

    private String intervalLabel() {
        return "A cada " + SettingsStore.interval(this) + " min  ·  Editar  ›";
    }

    private void reschedulePreventive() {
        if (!SettingsStore.enabled(this)) return;
        try { AuthService.launch(this, AuthService.ACTION_SETTINGS); }
        catch (RuntimeException ex) {
            Toast.makeText(this, "O ajuste será aplicado na próxima verificação.", Toast.LENGTH_SHORT).show();
        }
    }

    private void editInterval() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setKeyListener(DigitsKeyListener.getInstance("0123456789"));
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        input.setText(String.valueOf(SettingsStore.interval(this)));
        input.setSelectAllOnFocus(true);
        input.setContentDescription("Intervalo em minutos, de 5 a 1440");
        LinearLayout area = column();
        area.setPadding(dp(22), dp(5), dp(22), 0);
        area.addView(input, new LinearLayout.LayoutParams(-1, dp(50)));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Validação preventiva")
                .setMessage("Intervalo em minutos, de 5 a 1440. A contagem começa ao salvar ou ao confirmar a conexão. O switch ativa a renovação.")
                .setView(area).setNegativeButton("Cancelar", null)
                .setPositiveButton("Salvar", null).create();
        dialog.setOnShowListener(d -> {
            input.requestFocus();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                int minutes;
                try { minutes = Integer.parseInt(input.getText().toString()); }
                catch (NumberFormatException ex) { minutes = 0; }
                if (!RecoveryPolicy.validMinutes(minutes)) {
                    input.setError("Use de 5 a 1440 minutos.");
                    return;
                }
                SettingsStore.interval(this, minutes);
                intervalLink.setText(intervalLabel());
                if (SettingsStore.preventive(this)) reschedulePreventive();
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private void buildStatus(LinearLayout root) {
        LinearLayout panel = card(root, 13);
        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        phaseDot = text(titleRow, "●", 15, MUTED, true);
        phaseDot.setPadding(0, 0, dp(8), 0);
        phaseTitle = text(titleRow, "Monitoramento pausado", 16, WHITE, true);
        titleRow.addView(new View(this), new LinearLayout.LayoutParams(0, dp(1), 1f));
        busyIndicator = new ProgressBar(this);
        busyIndicator.setIndeterminate(true);
        busyIndicator.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
        busyIndicator.setVisibility(View.GONE);
        titleRow.addView(busyIndicator, new LinearLayout.LayoutParams(dp(23), dp(23)));
        panel.addView(titleRow);
        phaseDetails = text(panel, "Pronto para iniciar.", 12, MUTED, false);
        phaseDetails.setMaxLines(2);
        phaseDetails.setEllipsize(TextUtils.TruncateAt.END);
        space(panel, 11);
        authenticate = primaryButton("Autenticar agora");
        panel.addView(authenticate, new LinearLayout.LayoutParams(-1, dp(46)));
        authenticate.setOnClickListener(v -> requestStart(true));
    }

    private void buildStats(LinearLayout root) {
        LinearLayout tiles = row();
        validCount = addStat(tiles, "Validações", "✓", ACCENT);
        spaceHorizontal(tiles, 7);
        attemptCount = addStat(tiles, "Tentativas", "↻", BLUE);
        spaceHorizontal(tiles, 7);
        failureCount = addStat(tiles, "Falhas", "×", ORANGE);
        root.addView(tiles);
        totalText = text(root, "Total confirmado: 0", 11, MUTED, false);
        totalText.setPadding(dp(3), dp(7), 0, 0);
    }

    private TextView addStat(LinearLayout parent, String label, String symbol, int accent) {
        LinearLayout tile = column();
        tile.setPadding(dp(10), dp(8), dp(10), dp(8));
        tile.setBackground(background(SURFACE, 12, STROKE));
        parent.addView(tile, new LinearLayout.LayoutParams(0, dp(77), 1f));
        LinearLayout top = row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        text(top, symbol, 19, accent, true);
        spaceHorizontal(top, 5);
        TextView count = text(top, "0", 21, WHITE, true);
        tile.addView(top);
        TextView caption = text(tile, label, 11, MUTED, false);
        caption.setMaxLines(1);
        return count;
    }

    private void buildHistory(LinearLayout root) {
        LinearLayout panel = card(root, 13);
        LinearLayout row = row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        text(row, "Última atividade", 13, WHITE, true);
        row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        historyToggle = text(row, "Histórico  ▾", 12, ACCENT, true);
        historyToggle.setPadding(dp(10), dp(4), 0, dp(4));
        historyToggle.setContentDescription("Expandir histórico de até oito eventos");
        historyToggle.setOnClickListener(v -> {
            historyExpanded = !historyExpanded;
            historyList.setVisibility(historyExpanded ? View.VISIBLE : View.GONE);
            historyToggle.setText(historyExpanded ? "Ocultar  ▴" : "Histórico  ▾");
            lastHistory = null;
            updateHistory();
        });
        panel.addView(row);
        eventSummary = text(panel, "Nenhum evento registrado.", 12, MUTED, false);
        eventSummary.setMaxLines(2);
        eventSummary.setEllipsize(TextUtils.TruncateAt.END);
        historyList = column();
        historyList.setVisibility(View.GONE);
        panel.addView(historyList);
    }

    private void buildDiagnostics(LinearLayout root) {
        LinearLayout panel = card(root, 12);
        diagnosticHeading = text(panel, "Diagnóstico de rede  ▾", 13, ACCENT, true);
        diagnosticHeading.setPadding(0, dp(3), 0, dp(5));
        diagnosticHeading.setOnClickListener(v -> {
            diagnosticExpanded = !diagnosticExpanded;
            diagnosticContents.setVisibility(diagnosticExpanded ? View.VISIBLE : View.GONE);
            diagnosticHeading.setText(diagnosticExpanded ? "Diagnóstico de rede  ▴" : "Diagnóstico de rede  ▾");
            updateDiagnostics();
        });
        diagnosticContents = column();
        diagnosticContents.setVisibility(View.GONE);
        panel.addView(diagnosticContents);
        text(diagnosticContents,
                "Capture eventos do Wi-Fi, respostas HTTP e a notificação de login, sem VPN.",
                11, MUTED, false);
        space(diagnosticContents, 9);
        LinearLayout controls = row();
        controls.setGravity(Gravity.CENTER_VERTICAL);
        text(controls, "Duração", 12, WHITE, true);
        spaceHorizontal(controls, 8);
        diagnosticMinutes = new EditText(this);
        diagnosticMinutes.setInputType(InputType.TYPE_CLASS_NUMBER);
        diagnosticMinutes.setKeyListener(DigitsKeyListener.getInstance("0123456789"));
        diagnosticMinutes.setFilters(new InputFilter[]{new InputFilter.LengthFilter(3)});
        diagnosticMinutes.setSingleLine(true);
        diagnosticMinutes.setTextColor(WHITE);
        diagnosticMinutes.setHintTextColor(MUTED);
        diagnosticMinutes.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        diagnosticMinutes.setHint("min");
        diagnosticMinutes.setContentDescription("Duração da coleta, entre 1 e 180 minutos");
        diagnosticMinutes.setPadding(dp(8), 0, dp(8), 0);
        diagnosticMinutes.setBackground(background(Color.rgb(15, 27, 45), 10, STROKE));
        controls.addView(diagnosticMinutes, new LinearLayout.LayoutParams(dp(66), dp(40)));
        spaceHorizontal(controls, 8);
        diagnosticToggle = outlineButton("Iniciar coleta");
        controls.addView(diagnosticToggle, new LinearLayout.LayoutParams(0, dp(40), 1f));
        diagnosticToggle.setOnClickListener(v -> toggleDiagnostic());
        diagnosticContents.addView(controls);
        space(diagnosticContents, 7);
        diagnosticStatus = text(diagnosticContents, "Coleta desligada", 11, MUTED, false);
        notificationAccessStatus = text(diagnosticContents, "Notificações do sistema: acesso não autorizado", 11, MUTED, false);
        space(diagnosticContents, 7);
        Button access = outlineButton("Detectar notificação do Android");
        diagnosticContents.addView(access, new LinearLayout.LayoutParams(-1, dp(40)));
        access.setOnClickListener(v -> offerDiagnosticNotificationAccess());
        space(diagnosticContents, 7);
        Button export = outlineButton("Exportar log para Downloads");
        diagnosticContents.addView(export, new LinearLayout.LayoutParams(-1, dp(40)));
        export.setOnClickListener(v -> exportDiagnostic());
    }

    private void offerDiagnosticNotificationAccess() {
        if (hasNotificationAccess()) {
            Toast.makeText(this, "Detecção de avisos do Android já autorizada.", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Diagnóstico: notificação de login")
                .setMessage("Opcional e apenas para a coleta. O Android concede acesso amplo "
                        + "às notificações, mas o AirLace só registra a ocorrência de avisos "
                        + "do portal cativo do sistema, sem guardar títulos ou mensagens. "
                        + "Você pode revogar esse acesso quando terminar.")
                .setNegativeButton("Sem observar notificações", (d, w) -> {})
                .setPositiveButton("Autorizar no Android", (d, w) -> {
                    try { startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); }
                    catch (RuntimeException ex) {
                        Toast.makeText(this, "Configuração indisponível neste Android", Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    private boolean hasNotificationAccess() {
        NotificationManager nm = (NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        return Build.VERSION.SDK_INT >= 27 && nm != null && nm.isNotificationListenerAccessGranted(
                new ComponentName(this, PortalNotificationObserver.class));
    }

    private void toggleDiagnostic() {
        if (DiagnosticLog.isActive(this)) {
            DiagnosticLog.stop(this);
            try { AuthService.launch(this, AuthService.ACTION_DIAGNOSTIC_STOP); }
            catch (RuntimeException ignored) { }
            Toast.makeText(this, "Coleta encerrada. Exporte o arquivo.", Toast.LENGTH_SHORT).show();
        } else {
            String value = diagnosticMinutes.getText().toString().trim();
            int minutes;
            try { minutes = Integer.parseInt(value); }
            catch (NumberFormatException ex) { minutes = 0; }
            if (minutes < 1 || minutes > 180) {
                diagnosticMinutes.setError("Escolha entre 1 e 180 minutos");
                diagnosticMinutes.requestFocus();
                return;
            }
            try {
                DiagnosticLog.start(this, minutes);
                DiagnosticLog.event(this, "NOTIFICATION_PERMISSION",
                        "granted=" + hasNotificationAccess());
                if (hasNotificationAccess()) PortalNotificationObserver.resumeWhenDiagnosing(this);
                PortalNotificationObserver.scanNow(this);
                AuthService.launch(this, AuthService.ACTION_DIAGNOSTIC_START);
                Toast.makeText(this, "Diagnóstico iniciado por " + minutes + " minutos", Toast.LENGTH_SHORT).show();
                if (!hasNotificationAccess()) offerDiagnosticNotificationAccess();
            } catch (Exception ex) {
                DiagnosticLog.stop(this);
                Toast.makeText(this, "Não foi possível iniciar o diagnóstico", Toast.LENGTH_LONG).show();
            }
        }
        updateDiagnostics();
    }

    private void updateDiagnostics() {
        if (diagnosticToggle == null) return;
        boolean active = DiagnosticLog.isActive(this);
        diagnosticToggle.setText(active ? "Encerrar coleta" : "Iniciar coleta");
        diagnosticMinutes.setEnabled(!active);
        long minutesLeft = (DiagnosticLog.remainingMs(this) + 59_999L) / 60_000L;
        diagnosticStatus.setText(active ? "Capturando · faltam até " + minutesLeft + " min"
                : DiagnosticLog.hasLog(this) ? "Coleta encerrada · pronta para exportar"
                : "Nenhuma coleta realizada");
        notificationAccessStatus.setText(hasNotificationAccess()
                ? "Notificações: acesso autorizado para identificar o login"
                : "Notificações: acesso opcional não autorizado");
    }

    private void exportDiagnostic() {
        if (!DiagnosticLog.hasLog(this)) {
            Toast.makeText(this, "Nenhum diagnóstico disponível", Toast.LENGTH_SHORT).show();
            return;
        }
        if (DiagnosticLog.isActive(this)) {
            new AlertDialog.Builder(this)
                    .setMessage("Encerrar a coleta e salvar o arquivo de diagnóstico?")
                    .setNegativeButton("Cancelar", (d, w) -> {})
                    .setPositiveButton("Encerrar e salvar", (d, w) -> {
                        toggleDiagnostic();
                        openDiagnosticFilePicker();
                    }).show();
        } else openDiagnosticFilePicker();
    }

    private void openDiagnosticFilePicker() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        String timestamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
        intent.putExtra(Intent.EXTRA_TITLE, "AirLace-diagnostico-" + timestamp + ".txt");
        startActivityForResult(intent, EXPORT_DIAGNOSTIC);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == BATTERY_CONSENT) {
            PowerManager power = (PowerManager)getSystemService(POWER_SERVICE);
            boolean granted = power != null && power.isIgnoringBatteryOptimizations(getPackageName());
            Toast.makeText(this, granted ? "Isenção de bateria autorizada pelo Android"
                    : "Isenção de bateria não concedida", Toast.LENGTH_LONG).show();
            return;
        }
        if (requestCode != EXPORT_DIAGNOSTIC || resultCode != RESULT_OK
                || data == null || data.getData() == null) return;
        try (FileInputStream in = new FileInputStream(DiagnosticLog.logFile(this));
                OutputStream out = getContentResolver().openOutputStream(data.getData())) {
            if (out == null) throw new java.io.IOException("No output stream");
            byte[] buffer = new byte[4096]; int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            Toast.makeText(this, "Diagnóstico salvo na pasta escolhida", Toast.LENGTH_LONG).show();
        } catch (Exception ex) {
            Toast.makeText(this, "Não foi possível exportar o diagnóstico", Toast.LENGTH_LONG).show();
        }
    }

    private Switch sharing;
    private TextView shareState, shareInfo;
    private Button editNetwork, selectBand, newDevice, receive;
    private LinearLayout shareDetails;
    private ImageView networkQr;
    private android.graphics.Bitmap qrImage;
    private String qrKey="";
    private boolean shareRequested, updatingShare;
    private long startingUntil;
    private static final int NEARBY = 96;

    private void buildSharing(LinearLayout root) {
        LinearLayout box=card(root,12);
        sharing=addSwitchRow(box,"Compartilhar internet","",false,true);
        sharing.setOnCheckedChangeListener((v,on)->{
            if(updatingShare)return;
            if(on)requestSharing();
            else {
                shareRequested=false;
                startingUntil=0;
                ShareService.last="Compartilhamento desligado";
                LinkCore.data(this).edit().putBoolean("auto_share",false).commit();
                stopService(new Intent(this,ShareService.class));
                handler.postDelayed(this::renderSharing,250);
            }
        });
        LinearLayout tools=row();
        box.addView(tools);
        editNetwork=outlineButton("Rede e senha");
        selectBand=outlineButton("Banda");
        receive=outlineButton("Receber");
        for(Button b:new Button[]{editNetwork,selectBand,receive}){
            if(b!=editNetwork)spaceHorizontal(tools,6);
            b.setMinWidth(0);
            b.setTextSize(12);
            tools.addView(b,new LinearLayout.LayoutParams(0,dp(41),1f));
        }
        receive.setOnClickListener(v->openReceiver());
        editNetwork.setOnClickListener(v->editSharing());
        selectBand.setOnClickListener(v->chooseBand());
        shareDetails=column();
        box.addView(shareDetails);
        space(shareDetails,9);
        LinearLayout connection=row();
        connection.setGravity(Gravity.CENTER_VERTICAL);
        shareDetails.addView(connection);
        networkQr=new ImageView(this);
        networkQr.setContentDescription("Ampliar QR e ver senha da rede");
        connection.addView(networkQr,new LinearLayout.LayoutParams(dp(94),dp(94)));
        networkQr.setOnClickListener(v->showWifi());
        spaceHorizontal(connection,11);
        LinearLayout right=column();
        connection.addView(right,new LinearLayout.LayoutParams(0,-2,1f));
        shareInfo=text(right,"",13,WHITE,true);
        shareInfo.setOnClickListener(v->showWifi());
        space(right,6);
        newDevice=outlineButton("Aparelhos");
        right.addView(newDevice,new LinearLayout.LayoutParams(-1,dp(42)));
        newDevice.setOnClickListener(v->startActivity(new Intent(this,LinkActivity.class)
                .putExtra("advanced",true).putExtra("manage",true)));
        space(shareDetails,6);
        text(shareDetails,"Acesso automático para quem tem a senha. Configure o receptor só na primeira vez.",12,MUTED,false);
    }

    private void openReceiver(){startActivity(new Intent(this,LinkActivity.class));}
    private void advanced(){startActivity(new Intent(this,LinkActivity.class).putExtra("advanced",true));}
    private void requestSharing(){
        if(ReceiveService.live!=null){
            shareRequested=true;
            ReceiveService.disable(this);
            stopService(new Intent(this,ReceiveService.class));
            handler.postDelayed(()->{
                if(ReceiveService.live==null&&!isFinishing()&&!isDestroyed()&&sharing.isChecked())requestSharing();
                else {shareRequested=false;renderSharing();}
            },500);return;
        }
        if(Build.VERSION.SDK_INT<29 || !android.os.Process.is64Bit() || !LinkCore.loaded){
            Toast.makeText(this,"Para transmitir, use Android 10 ou superior em ARM64.",Toast.LENGTH_LONG).show();
            renderSharing();return;
        }
        shareRequested=true;
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.NEARBY_WIFI_DEVICES},NEARBY);
            return;
        }
        if(!SettingsStore.enabled(this) || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED)
            requestStart(false);
        else launchSharing();
    }
    private void launchSharing(){
        shareRequested=false;
        try{
            if(!LinkCore.data(this).edit().putBoolean("auto_share",true).commit())throw new IllegalStateException("share state");
            startForegroundService(new Intent(this,ShareService.class));
            startingUntil=android.os.SystemClock.elapsedRealtime()+1800;
            handler.postDelayed(this::renderSharing,350);
        }catch(RuntimeException denied){LinkCore.data(this).edit().putBoolean("auto_share",false).commit();ShareService.last="Confira as permissões de Wi-Fi.";}
        renderSharing();
    }
    private void renderSharing(){
        if(sharing==null || isFinishing() || isDestroyed())return;
        ShareService s=ShareService.live;
        long now=android.os.SystemClock.elapsedRealtime();
        if(s!=null)startingUntil=0;
        boolean active=s!=null || shareRequested || startingUntil>now;
        boolean ready=s!=null && !s.address.isEmpty();
        updatingShare=true;
        sharing.setChecked(active);
        updatingShare=false;
        shareState.setText(s==null && active?"Iniciando…":ShareService.last);
        shareState.setTextColor(ready?ACCENT:MUTED);
        selectBand.setText(LinkCore.bandTitle(this));
        editNetwork.setEnabled(s==null || s.editable());
        selectBand.setEnabled(editNetwork.isEnabled());
        receive.setVisibility(active?View.GONE:View.VISIBLE);
        receive.setText(ReceiveService.live!=null?"Receptor ativo":"Receber");
        shareDetails.setVisibility(ready?View.VISIBLE:View.GONE);
        if(!ready){
            if(!qrKey.isEmpty()){
                qrImage=null;qrKey="";networkQr.setImageDrawable(null);
                getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
            }
            return;
        }
        if(qrKey.isEmpty())getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        String name=LinkCore.name(this),pass;
        try {pass=LinkCore.secret(this);} catch(RuntimeException unavailable){shareInfo.setText("Armazenamento seguro indisponível.");return;}
        if(!qrKey.equals(pass)){
            qrKey=pass;
            try{
                com.google.zxing.common.BitMatrix m=ShareIdentity.qr(name,pass);
                int[] pixels=ShareIdentity.pixels(m);
                qrImage=android.graphics.Bitmap.createBitmap(pixels,m.getWidth(),m.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
                networkQr.setImageBitmap(qrImage);
            }catch(com.google.zxing.WriterException e){qrImage=null;networkQr.setImageDrawable(null);}
        }
        shareInfo.setText(name+"  ·  Ver senha\n"+s.details());
    }

    private void showWifi(){
        if(ShareService.live==null)return;
        final String secret;
        try {secret=LinkCore.secret(this);} catch(RuntimeException unavailable){Toast.makeText(this,"Armazenamento seguro indisponível.",Toast.LENGTH_LONG).show();return;}
        ImageView large=new ImageView(this);
        large.setImageBitmap(qrImage);
        large.setAdjustViewBounds(true);
        large.setMaxHeight(dp(300));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(LinkCore.name(this))
                .setMessage("Senha do Wi-Fi\n"+secret+"\n\nAbra o AirLace no receptor só na primeira configuração.")
                .setView(large).setPositiveButton("Fechar",null).create();
        dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }
    private void editSharing(){
        LinearLayout form=column();
        form.setPadding(dp(22),dp(8),dp(22),0);
        text(form,"Senha do Wi-Fi",14,MUTED,true);
        EditText password=new EditText(this);
        password.setSingleLine();
        password.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setFilters(new InputFilter[]{new InputFilter.LengthFilter(63)});
        final String previous;
        try {previous=LinkCore.secret(this);}catch(RuntimeException unavailable){Toast.makeText(this,"Armazenamento seguro indisponível.",Toast.LENGTH_LONG).show();return;}
        password.setText(previous);
        password.setSelectAllOnFocus(true);
        form.addView(password);
        android.widget.CheckBox reveal=new android.widget.CheckBox(this);
        reveal.setText("Mostrar senha");
        reveal.setOnCheckedChangeListener((b,on)->{
            password.setTransformationMethod(on?null:android.text.method.PasswordTransformationMethod.getInstance());
            password.setSelection(password.length());
        });
        form.addView(reveal);
        text(form,"Use de 8 a 63 caracteres, sem acentos. Quem tem a senha pode entrar automaticamente.",13,MUTED,false);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(LinkCore.name(this))
                .setMessage(ShareService.live!=null?"Trocar a senha desconecta os aparelhos.":"Use esta rede para conectar os outros aparelhos.")
                .setView(form).setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null).create();
        dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String value=password.getText().toString();
            if(!ShareIdentity.goodPassword(value)){password.setError("Use de 8 a 63 caracteres ASCII visíveis.");return;}
            if(!previous.equals(value)){
                if(!canChangeNetwork())return;
                if(!LinkCore.setSecret(this,value)){password.setError("Armazenamento seguro indisponível.");return;}
                applyNetwork();
            }
            dialog.dismiss();
        });
    }
    private void chooseBand(){
        new AlertDialog.Builder(this).setTitle(ShareService.live==null?"Frequência":"Trocar a banda desconecta os aparelhos")
            .setItems(new String[]{"Automático","2,4 GHz","5 GHz"},(dialog,i)->{
                int band=i==0?0:i==1?2:5;
                if(band==LinkCore.data(this).getInt("band",0)||!canChangeNetwork())return;
                LinkCore.data(this).edit().putInt("band",band).apply();
                applyNetwork();
            }).show();
    }
    private boolean canChangeNetwork(){
        ShareService s=ShareService.live;
        if(s==null || s.editable())return true;
        Toast.makeText(this,"Aguarde a criação da rede.",Toast.LENGTH_SHORT).show();return false;
    }
    private void applyNetwork(){
        ShareService s=ShareService.live;
        if(s!=null)s.restartGroup();
        renderSharing();
    }

    private void buildFooter(LinearLayout root) {
        LinearLayout foot = row();
        foot.setGravity(Gravity.CENTER_VERTICAL);
        TextView wifi = text(foot, "Aparelhos e opções  ›", 12, ACCENT, true);
        wifi.setPadding(0, dp(12), dp(8), dp(12));
        wifi.setOnClickListener(v -> advanced());
        foot.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView system = text(foot, "Permissões  ›", 11, ACCENT, true);
        system.setPadding(dp(8), dp(8), 0, dp(8));
        system.setOnClickListener(v -> showPermissionOverview(false));
        root.addView(foot);
    }

    private void requestStart(boolean manual) {
        // Read unsaved input too: the main action must work without a separate save step.
        String number = digits(phone.getText().toString());
        if (number.matches("[0-9]{11}") && !number.equals(SettingsStore.phone(this))) {
            if (!SettingsStore.savePhone(this,number)) {
                shareRequested=false;
                Toast.makeText(this,"Não foi possível proteger o telefone. Confira o armazenamento seguro.",Toast.LENGTH_LONG).show();
                updateDashboard();
                return;
            }
        } else if (!number.isEmpty() && !number.matches("[0-9]{11}")) {
            phone.setError("Para o WiFiLivreSP, use 11 dígitos.");
        }
        if (Build.VERSION.SDK_INT >= 23 &&
                checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissionPending = true; pendingManual = manual;
            if (Build.VERSION.SDK_INT >= 31)
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}, 41);
            else requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 41);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 42);
        }
        startService(manual);
    }

    private void startService(boolean manual) {
        boolean previouslyEnabled = SettingsStore.enabled(this);
        SettingsStore.enabled(this, true);
        try {
            AuthService.launch(this, manual ? AuthService.ACTION_LOGIN_NOW : AuthService.ACTION_START);
            if(shareRequested)launchSharing();
            if (manual && !previouslyEnabled) Toast.makeText(this, "Monitoramento ativado junto com a autenticação.", Toast.LENGTH_SHORT).show();
        } catch (RuntimeException e) {
            shareRequested=false;
            SettingsStore.enabled(this, previouslyEnabled);
            Toast.makeText(this, "Não foi possível iniciar o serviço. Verifique as permissões.", Toast.LENGTH_LONG).show();
        }
        updateDashboard();
    }

    /** One optional introduction per installation/profile; never auto-starts monitor. */
    private void offerInitialPermissions() {
        if (isFinishing() || SettingsStore.prefs(this).getBoolean("intro_permissions_shown", false)) return;
        SettingsStore.prefs(this).edit().putBoolean("intro_permissions_shown", true).apply();
        showPermissionOverview(true);
    }

    private void showPermissionOverview(boolean firstRun) {
        new AlertDialog.Builder(this)
                .setTitle(firstRun ? "Preparar o AirLace" : "Permissões do AirLace")
                .setMessage((firstRun?"Neste aparelho, você quer receber internet ou monitorar o Wi-Fi?\n\n":"")
                        +"Para receber internet, entre na rede DIRECT-LK e confirme a VPN no primeiro acesso.\n\n"
                        +"Para monitorar, permita localização precisa para identificar o Wi-Fi e notificações para ver o status. A exceção de bateria é opcional. O diagnóstico tem permissões separadas.")
                .setNegativeButton("Agora não", (d, w) -> {})
                .setNeutralButton(firstRun?"Receber internet":"Somente bateria", (d, w) -> {if(firstRun)openReceiver();else offerBatteryExemption(false);})
                .setPositiveButton(firstRun?"Monitorar Wi-Fi":"Configurar permissões", (d, w) -> {
                    onboardingFlow = true;
                    continueOnboarding();
                })
                .show();
    }

    /** Small sequential flow, respecting refusal; never repeats a denied permission. */
    private void continueOnboarding() {
        if (!onboardingFlow || isFinishing()) return;
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            if (Build.VERSION.SDK_INT >= 31) {
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}, INTRO_LOCATION);
            } else requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, INTRO_LOCATION);
            return;
        }
        continueOnboardingNotifications();
    }

    private void continueOnboardingNotifications() {
        if (!onboardingFlow || isFinishing()) return;
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, INTRO_NOTIFICATIONS);
            return;
        }
        completeOnboarding();
    }

    private void completeOnboarding() {
        if (!onboardingFlow) return;
        onboardingFlow = false;
        offerBatteryExemption(true);
    }

    /** The system owns the consent dialog. The app never grants itself an exemption. */
    private void offerBatteryExemption(boolean onlyOnce) {
        PowerManager pm = (PowerManager)getSystemService(POWER_SERVICE);
        if (pm == null || pm.isIgnoringBatteryOptimizations(getPackageName())) {
            if (!onlyOnce) Toast.makeText(this, "O AirLace já tem isenção de bateria.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (onlyOnce && SettingsStore.prefs(this).getBoolean("battery_prompted", false)) return;
        if (onlyOnce) SettingsStore.prefs(this).edit().putBoolean("battery_prompted", true).apply();
        new AlertDialog.Builder(this)
                .setTitle("Conexão ativa com a tela bloqueada")
                .setMessage("O Android pode adiar as verificações de Wi-Fi durante o repouso. "
                        + "Deseja solicitar ao Android uma exceção de bateria para o AirLace? "
                        + "A decisão é sua, pode aumentar o consumo e pode ser revogada. "
                        + "Alguns fabricantes ainda aplicam outras restrições.")
                .setNegativeButton("Agora não", (dialog, which) -> {})
                .setNeutralButton("Outras opções", (dialog, which) -> openBatterySettings())
                .setPositiveButton("Solicitar permissão", (dialog, which) -> {
                    Intent request = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + getPackageName()));
                    try {
                        startActivityForResult(request, BATTERY_CONSENT);
                    } catch (RuntimeException unavailable) {
                        Toast.makeText(this, "Diálogo direto indisponível. Abrindo ajustes de bateria.", Toast.LENGTH_LONG).show();
                        openBatterySettings();
                    }
                })
                .show();
    }

    private void openBatterySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (RuntimeException unavailable) {
            try { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()))); }
            catch (RuntimeException ignored) { Toast.makeText(this, "Configuração indisponível", Toast.LENGTH_SHORT).show(); }
        }
    }

    private void requestStop() {
        SettingsStore.enabled(this, false);
        try { AuthService.launch(this, AuthService.ACTION_STOP); }
        catch (RuntimeException ignored) { }
        SettingsStore.status(this, "stopped", "Monitoramento pausado.", true);
        updateDashboard();
    }

    private boolean savePhone(boolean feedback) {
        String number = digits(phone.getText().toString());
        if (!number.matches("[0-9]{11}")) {
            phone.setError("O portal exige 11 dígitos.");
            if (feedback) Toast.makeText(this, "Digite DDD e telefone (11 dígitos).", Toast.LENGTH_SHORT).show();
            return false;
        }
        if (!SettingsStore.savePhone(this,number)) {
            if (feedback) Toast.makeText(this,"Armazenamento seguro indisponível.",Toast.LENGTH_LONG).show();
            return false;
        }
        ((InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(phone.getWindowToken(), 0);
        phone.clearFocus();
        if (feedback) Toast.makeText(this, "Telefone salvo somente neste aparelho.", Toast.LENGTH_SHORT).show();
        return true;
    }

    private static String digits(String s) { return s == null ? "" : s.replaceAll("\\D", ""); }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if(requestCode==NEARBY){
            if(results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED && shareRequested)requestSharing();
            else {shareRequested=false;Toast.makeText(this,"Permita dispositivos próximos para compartilhar.",Toast.LENGTH_LONG).show();}
        }else if (requestCode == 41 && permissionPending) {
            permissionPending = false;
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)
                startService(pendingManual);
            else {shareRequested=false;Toast.makeText(this, "Permita localização precisa para reconhecer a rede Wi-Fi.", Toast.LENGTH_LONG).show();}
        } else if (requestCode == INTRO_LOCATION) {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
                Toast.makeText(this, "Sem localização precisa, o SSID pode ficar oculto.", Toast.LENGTH_LONG).show();
            continueOnboardingNotifications();
        } else if (requestCode == INTRO_NOTIFICATIONS) {
            completeOnboarding();
        }
        updateDashboard();
    }

    @Override protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        UpdateChecks.badge(this,updatesButton);
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }

    private void updateDashboard() {
        renderSharing();
        updateDiagnostics();
        boolean enabled = SettingsStore.enabled(this);
        String phase = SettingsStore.phase(this);
        boolean busy = enabled && "authenticating".equals(phase);
        if (monitoring != null && monitoring.isChecked() != enabled) {
            syncingSwitch = true;
            monitoring.setChecked(enabled);
            syncingSwitch = false;
        }
        if (preventive != null && preventive.isChecked() != SettingsStore.preventive(this)) {
            syncingSwitch = true;
            preventive.setChecked(SettingsStore.preventive(this));
            syncingSwitch = false;
        }
        String heading = !enabled ? "Monitoramento pausado" : busy ? "Autenticando…" :
                "online".equals(phase) ? "Conexão ativa" :
                "failure".equals(phase) ? "Atenção à conexão" :
                "waiting".equals(phase) ? "Aguardando Wi-Fi" : "Monitorando rede";
        phaseTitle.setText(heading);
        phaseDot.setTextColor(!enabled ? MUTED : "failure".equals(phase) ? ORANGE : ACCENT);
        phaseDetails.setText(SettingsStore.status(this));
        busyIndicator.setVisibility(busy ? View.VISIBLE : View.GONE);
        authenticate.setEnabled(!busy);
        authenticate.setAlpha(busy ? .65f : 1f);
        authenticate.setText(busy ? "Autenticando…" : "Autenticar agora");
        validCount.setText(String.valueOf(SettingsStore.sessionSuccess(this)));
        attemptCount.setText(String.valueOf(SettingsStore.sessionAttempts(this)));
        failureCount.setText(String.valueOf(SettingsStore.sessionFailures(this)));
        totalText.setText("Total de validações confirmadas: " + SettingsStore.totalSuccess(this));
        updateHistory();
    }

    private void updateHistory() {
        String history = SettingsStore.history(this);
        if (history.equals(lastHistory)) return;
        lastHistory = history;
        eventSummary.setText(history.isEmpty() ? "Nenhum evento registrado nesta sessão." : history.split("\\n")[0]);
        if (!historyExpanded) return;
        historyList.removeAllViews();
        if (history.isEmpty()) {
            text(historyList, "Histórico vazio.", 11, MUTED, false);
            return;
        }
        divider(historyList, 7);
        String[] events = history.split("\\n");
        for (int i = 0; i < events.length && i < 8; i++) {
            TextView item = text(historyList, events[i], 11, i == 0 ? WHITE : MUTED, false);
            item.setMaxLines(2);
            item.setEllipsize(TextUtils.TruncateAt.END);
            if (i < events.length - 1) space(historyList, 6);
        }
    }

    private LinearLayout card(LinearLayout parent, int padding) {
        LinearLayout surface = column();
        surface.setPadding(dp(padding), dp(padding), dp(padding), dp(padding));
        surface.setBackground(background(SURFACE, 15, STROKE));
        parent.addView(surface, new LinearLayout.LayoutParams(-1, -2));
        return surface;
    }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL); return l; }
    private TextView text(LinearLayout p, String content, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(content);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(dp(1), 1.0f);
        p.addView(t, new LinearLayout.LayoutParams(-2, -2));
        return t;
    }
    private GradientDrawable background(int color, int radius, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        if (stroke != 0) drawable.setStroke(dp(1), stroke);
        return drawable;
    }
    private Button primaryButton(String label) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(Color.rgb(3, 26, 36));
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{ACCENT, BLUE});
        fill.setCornerRadius(dp(11));
        button.setBackground(fill);
        button.setPadding(dp(10), 0, dp(10), 0);
        button.setStateListAnimator(null);
        return button;
    }
    private Button outlineButton(String label) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(ACCENT);
        button.setBackground(background(SURFACE_RAISED, 10, STROKE));
        button.setPadding(dp(6), 0, dp(6), 0);
        button.setStateListAnimator(null);
        return button;
    }
    private void divider(LinearLayout root, int verticalSpace) {
        space(root, verticalSpace);
        View separator = new View(this);
        separator.setBackgroundColor(STROKE);
        root.addView(separator, new LinearLayout.LayoutParams(-1, dp(1)));
        space(root, verticalSpace);
    }
    private void space(LinearLayout root, int dp) { root.addView(new View(this), new LinearLayout.LayoutParams(1, dp(dp))); }
    private void spaceHorizontal(LinearLayout root, int dp) { root.addView(new View(this), new LinearLayout.LayoutParams(dp(dp), 1)); }
    private int dp(float value) { return (int)(getResources().getDisplayMetrics().density * value + .5f); }
}
