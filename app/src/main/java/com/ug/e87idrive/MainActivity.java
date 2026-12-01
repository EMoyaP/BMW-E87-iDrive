package com.ug.e87idrive;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.GridLayout;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@SuppressLint("SetTextI18n") // This fixed Spanish automotive UI is intentionally assembled in code.
public class MainActivity extends Activity {
    private static final int REQUEST_USB_DIAGNOSTIC_DIRECTORY = 301;
    private static final double LOW_RANGE_PROMPT_THRESHOLD_KM = 150d;
    private static final long LOW_RANGE_STATION_WAIT_MS = 8_000L;
    private static final String KEY_DEBUG_SPEED_LIMIT_TRANSITIONS =
            "debug_speed_limit_transitions";
    private int BG, PANEL, PANEL2, ACCENT, BLUE, TEXT, MUTED, LINE;
    private SharedPreferences vehiclePreferences, uiPreferences;
    private AppRepository apps;
    private LinearLayout root, vehicleRows, statusBar;
    private LinearLayout automaticUpdatePanel;
    private ProgressBar automaticFuelBar, automaticGitBar;
    private TextView automaticFuelState, automaticGitState;
    private LinearLayout boardSummaryRows;
    private LinearLayout fuelRows;
    private LinearLayout vehicleNoticeContent;
    private final DrivingViewPolicy drivingViewPolicy = new DrivingViewPolicy();
    private final DrivingContext drivingContext = new DrivingContext();
    private DrivingDashboardView drivingOverlay;
    private HeaderBrandView headerBrand;
    private RadioMediaBridge mediaBridge;
    private Bitmap currentMediaArtwork;
    private TextView modeShortcut;
    private Boolean manualDrivingOverride;
    private SpeedLimitView drivingSign;
    private RadarNoticeView drivingRadar;
    private InviveNoticeView drivingInvive;
    private TrafficIncidentNoticeView drivingIncident;
    private LinearLayout gaugeHome;
    private boolean drivingViewActive;
    private GridLayout quickGrid;
    private TextView clock, date, fuelHeading, fuelFooter, fuelRefresh;
    private TextView phoneDevice, phoneConnection;
    private TextView radioBand, radioStation, radioDetail;
    private SpeedGaugeView speedGauge;
    private SpeedLimitView speedLimitView;
    private RadarNoticeView radarNoticeView;
    private InviveNoticeView inviveNoticeView;
    private TextView speedLimitTitle, speedLimitState, speedLimitRefresh, speedLimitUpdateInfo, speedSource;
    private final java.util.Map<String, TextView> roleLabels = new java.util.LinkedHashMap<>();
    private final java.util.Map<String, TextView> roleHints = new java.util.LinkedHashMap<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private GpsSpeedProvider gps;
    private DiagnosticEngine diagnostics;
    private VehicleDataRepository vehicleData;
    private JancarRadioProvider oemRadio;
    private FuelStationProvider fuelStations;
    private SpeedLimitRepository speedLimits;
    private DgtSpeedRepository dgtSpeeds;
    private SpeedResolutionCoordinator speedResolver;
    private WhereAmIProvider whereAmI;
    private DataUpdateCoordinator updateCoordinator;
    private RadarRepository radars;
    private RadarRepository.Alert activeRadarAlert;
    private InviveRepository invive;
    private TrafficIncidentRepository trafficIncidents;
    private TomTomRoadDataRepository tomTomRoadData;
    private RadarSpeechAnnouncer radarSpeech;
    private BluetoothDeviceProvider bluetoothState;
    private UsbDiagnosticRecorder usbDiagnostics;
    private UsbDebugWizardDialog activeUsbWizard;
    private String lastCorrelationReport = "";
    private String bridgeMediaTitle = "", bridgeMediaArtist = "", bridgeMediaAlbum = "";
    private String homeTrackSignature;
    private boolean bridgeMediaPlaying;
    private long bridgeMediaDurationMs, bridgeMediaPositionMs, bridgeMediaCapturedAt;
    private ProgressBar homeMediaProgress;
    private TextView homeMediaTime, homeMediaState;
    private boolean foreground;
    private boolean usbCaptureRunning;
    private boolean startUsbCaptureAfterPicker;
    private boolean exportOemAfterPicker;
    private boolean exportFullAfterPicker;
    private boolean exportSnapshotAfterPicker;
    private boolean exportLogsAfterPicker;
    private boolean exportAutoBundleAfterPicker;
    private boolean usbWasMounted;
    private boolean usbMountStateInitialized;
    private boolean usbPromptedForCurrentMount;
    private boolean vehicleRefreshQueued;
    private final ExecutorService mapExecutor = Executors.newSingleThreadExecutor();
    private Location lastMapRoadCenter;
    private long lastMapRoadRequestAt;
    private long mapRoadRequestSequence;
    private boolean mapLoadRunning;
    private Location pendingMapLocation;
    // Geometry is immutable between bundle installs. Keep a local window ahead of the car.
    private java.util.List<OfflineRoadMapView.Road> cachedMapRoads = java.util.Collections.emptyList();
    private Location cachedMapCenter;
    private long cachedMapAt;
    private volatile boolean mapGeometryInvalidated;
    /** Signature of the last effective speed-limit state written to the opt-in debug log. */
    private String lastSpeedLimitTransitionSignature = "";
    private String lastSpeedLimitTransitionLabel = "sin dato";
    /** Last nearby map match used to bridge one asynchronous lookup gap while parked. */
    private SpeedLimitRepository.Match lastDisplayedSpeedLimitMatch;
    private Location lastDisplayedSpeedLimitLocation;
    private long lastDisplayedSpeedLimitAt;
    private Button speedLimitDebugButton;
    private boolean interruptedUpdateChecked;
    private boolean lowRangePromptShownThisLaunch;
    private boolean lowRangeStationWaitScheduled;
    private AlertDialog lowRangeDialog;
    private final Runnable lowRangePromptTimeout = () -> {
        lowRangeStationWaitScheduled = false;
        maybeShowLowRangePrompt(true);
    };
    private final Runnable automaticUpdateUiRefresh = new Runnable() {
        @Override public void run() {
            refreshAutomaticUpdateProgress();
            if (foreground) handler.postDelayed(this, 800L);
        }
    };
    /** Gives the asynchronous local road matcher one independent UI frame after a GPS fix. */
    private final Runnable delayedSpeedLimitUiRefresh = () -> {
        if (!foreground || isFinishing() || isDestroyed()) return;
        refreshSpeedLimitWidget();
        refreshRadarWidget();
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        AppSessionLog.event("APP", "MainActivity creada");
        AppSessionLog.event("SEMILLAS DGT", BundledSeedProvenance.summary(this));
        hideUi();
        vehiclePreferences = getSharedPreferences("vehicle", MODE_PRIVATE);
        uiPreferences = getSharedPreferences("ui", MODE_PRIVATE);
        radarSpeech = new RadarSpeechAnnouncer(this, uiPreferences);
        apps = new AppRepository(this);
        diagnostics = new DiagnosticEngine(this);
        usbDiagnostics = new UsbDiagnosticRecorder(this);
        fuelStations = new FuelStationProvider(this, snapshot -> {
            refreshFuelWidget(snapshot);
            Location current = gps == null ? null : gps.getLastLocation();
            if (current != null && drivingOverlay != null) requestMapRoads(current, true);
        });
        // This vehicle is a 118d. Driving mode always compares the official diesel prices;
        // keeping one product also avoids presenting a petrol price under a diesel label.
        if (fuelStations.getProductId() != FuelStationProvider.DEFAULT_PRODUCT_ID) {
            fuelStations.configure(FuelStationProvider.DEFAULT_PRODUCT_ID,
                    fuelStations.getRadiusKm());
        }
        speedLimits = new SpeedLimitRepository(this, () -> {
            mapGeometryInvalidated = true;
            // A GPS fix can arrive before the provincial SQLite seed finishes. Refresh the
            // visual map once its transaction commits, even if the vehicle is stationary.
            Location current = gps == null ? null : gps.getLastLocation();
            if (current != null && drivingOverlay != null) requestMapRoads(current, true);
        });
        dgtSpeeds = new DgtSpeedRepository(this);
        tomTomRoadData = new TomTomRoadDataRepository(this, () -> runOnUiThread(() -> {
            Location current = gps == null ? null : gps.getLastLocation();
            if (current != null) requestMapRoads(current, true);
            scheduleVehicleRefresh();
        }));
        speedResolver = new SpeedResolutionCoordinator(speedLimits, dgtSpeeds, tomTomRoadData);
        speedLimits.setLookupReadyListener(() -> {
            if (isFinishing() || isDestroyed()) return;
            // The GPS callback already coalesces a vehicle refresh. If the worker finishes
            // after that 150 ms frame was queued, scheduleVehicleRefresh() would be ignored
            // and the freshly resolved limit would never reach the sign. Refresh this small
            // visual slice independently when the asynchronous lookup publishes its result.
            handler.post(() -> {
                if (!foreground || isFinishing() || isDestroyed()) return;
                refreshSpeedLimitWidget();
                refreshRadarWidget();
            });
        });
        whereAmI = new WhereAmIProvider(this, label -> runOnUiThread(() -> {
            if (drivingOverlay != null) drivingOverlay.whereAmI(label);
        }));
        radars = new RadarRepository(this, () -> speedLimits == null
                ? "AUTO" : speedLimits.automaticProvince(gps == null ? null : gps.getLastLocation()));
        invive = new InviveRepository(this);
        trafficIncidents = new TrafficIncidentRepository(this, () -> runOnUiThread(() -> {
            Location current=gps==null?null:gps.getLastLocation();
            if(current!=null)requestMapRoads(current,true);
            refreshRadarWidget();
        }));
        updateCoordinator = new DataUpdateCoordinator(speedLimits, fuelStations, radars,
                dgtSpeeds, invive);
        bluetoothState = new BluetoothDeviceProvider(this, this::refreshPhoneWidget);
        gps = new GpsSpeedProvider(this, (location, kmh) -> runOnUiThread(() -> {
            // Location callbacks can already be queued when Android destroys this Activity.
            // Do not let one touch repositories that are stopping with the old screen.
            if (isFinishing() || isDestroyed()) return;
            LastKnownLocationStore.save(getApplicationContext(), location);
            drivingContext.position(location, kmh);
            if (mediaBridge != null) mediaBridge.updateLocationStatus(location);
            long nowElapsed = android.os.SystemClock.elapsedRealtime();
            long fixMs = location.getElapsedRealtimeNanos() / 1_000_000L;
            if (fixMs <= 0L || fixMs > nowElapsed + 1_000L) fixMs = nowElapsed;
            boolean reliable = kmh != null && Double.isFinite(kmh) && location.hasAccuracy()
                    && location.getAccuracy() <= 25f && nowElapsed - fixMs <= 5_000L;
            boolean automaticMode = drivingViewPolicy.accept(fixMs, kmh == null ? 0d : kmh, reliable);
            if (manualDrivingOverride != null) {
                if (automaticMode == manualDrivingOverride) manualDrivingOverride = null;
            } else if (uiPreferences.getBoolean("automatic_driving_view", true)) {
                setDrivingView(automaticMode);
            }
            if (drivingOverlay != null) {
                drivingOverlay.mapLocation(location, kmh);
                requestMapRoads(location);
            }
            fuelStations.onLocation(location);
            speedLimits.onLocation(location, kmh);
            // The road lookup runs off the main thread and can finish after the coalesced
            // vehicle refresh. Give the sign a second frame so the driving overlay cannot
            // remain blank simply because the first frame raced the SQLite lookup.
            handler.removeCallbacks(delayedSpeedLimitUiRefresh);
            handler.postDelayed(delayedSpeedLimitUiRefresh, 1_000L);
            radars.onLocation(location);
            trafficIncidents.onLocation(location);
            tomTomRoadData.onLocation(location, kmh);
            scheduleVehicleRefresh();
        }));
        vehicleData = new VehicleDataRepository(this, gps, diagnostics, () -> {
            scheduleVehicleRefresh();
        });
        oemRadio = new JancarRadioProvider(this, this::refreshRadioWidget);
        applyPalette();
        buildUi();
        startClock();
        requestLocationIfNeeded();
    }

    @Override protected void onResume() {
        super.onResume();
        if (mediaBridge == null) mediaBridge = new RadioMediaBridge();
        mediaBridge.start(getApplicationContext(), data -> {
            if ("location".equals(data.optString("type"))) {
                if (gps != null && foreground) gps.acceptPhoneLocation(data);
                return;
            }
            if (bridgeMediaCapturedAt == 0L || android.os.SystemClock.elapsedRealtime()
                    - bridgeMediaCapturedAt > 15_000L) toast("Teléfono conectado · Bridge multimedia detectado");
            String title = data.optString("title", "").trim();
            String artist = data.optString("artist", "").trim();
            String album = data.optString("album", "").trim();
            if (data.has("artJpeg")) {
                String art = data.optString("artJpeg", "");
                currentMediaArtwork = null;
                if (!art.isEmpty()) {
                    try {
                        byte[] image = android.util.Base64.decode(art, android.util.Base64.DEFAULT);
                        currentMediaArtwork = BitmapFactory.decodeByteArray(image, 0, image.length);
                    } catch (Exception ignored) { }
                }
            }
            if (title.isEmpty()) { title = ""; artist = ""; album = ""; currentMediaArtwork = null; }
            bridgeMediaTitle = title;
            bridgeMediaArtist = artist;
            bridgeMediaAlbum = album;
            bridgeMediaPlaying = data.optBoolean("playing", false);
            bridgeMediaDurationMs = Math.max(0L, data.optLong("durationMs", 0L));
            bridgeMediaPositionMs = Math.max(0L, data.optLong("positionMs", 0L));
            bridgeMediaCapturedAt = android.os.SystemClock.elapsedRealtime();
            // Keep the BMW logo on the home screen; the recovered player card occupies
            // the six shortcut cells below, as originally requested.
            if (headerBrand != null) headerBrand.setTrack(null, null, null);
            if (drivingOverlay != null) drivingOverlay.mediaTrack(title, artist, album, currentMediaArtwork);
            if (drivingOverlay != null) drivingOverlay.mediaPlaying(bridgeMediaPlaying);
            refreshQuick();
        });
        AppSessionLog.event("APP", "Sesión visible; iniciando proveedores pasivos");
        foreground = true;
        checkRemovableUsb();
        hideUi();
        if (hasBackgroundUpdate()) {
            toast("Actualización en segundo plano: "
                    + UpdateProgressStore.currentMessage(getApplicationContext()));
        }
        autoDetectApps();
        refreshAll();
        gps.start();
        bluetoothState.start();
        oemRadio.start();
        fuelStations.start(gps.getLastLocation());
        speedLimits.start(gps.getLastLocation());
        dgtSpeeds.start();
        radars.start(gps.getLastLocation());
        invive.start(speedLimits.automaticProvince(gps.getLastLocation()));
        trafficIncidents.start(gps.getLastLocation());
        tomTomRoadData.start();
        vehicleData.start();
        diagnostics.startPassiveProbe();
        if (!interruptedUpdateChecked) {
            interruptedUpdateChecked = true;
            handler.postDelayed(this::resumeInterruptedUpdate, 800L);
        }
        handler.removeCallbacks(automaticUpdateUiRefresh);
        handler.post(automaticUpdateUiRefresh);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideUi();
    }

    @Override protected void onPause() {
        AppSessionLog.event("APP", "Sesión en segundo plano; deteniendo sondeos periódicos");
        foreground = false;
        if (mediaBridge != null) mediaBridge.stop();
        mediaBridge = null;
        handler.removeCallbacks(automaticUpdateUiRefresh);
        gps.stop();
        bluetoothState.stop();
        oemRadio.stop();
        // Live incidents belong to the visible driving screen, not to the independent
        // data-update job. Never keep its location/network callbacks alive in background.
        trafficIncidents.stop();
        tomTomRoadData.stop();
        if (!hasBackgroundUpdate()) {
            fuelStations.stop();
            speedLimits.stop();
            dgtSpeeds.stop();
            radars.stop();
            invive.stop();
        } else {
            AppSessionLog.event("ACTUALIZACIÓN", "Continúa en segundo plano aunque la radio cambie de pantalla");
        }
        if (radarSpeech != null) radarSpeech.stop();
        if (!usbCaptureRunning) {
            diagnostics.stopPassiveProbe();
            vehicleData.stop();
        }
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (activeUsbWizard != null && activeUsbWizard.isRunning()) activeUsbWizard.finishFromHost();
        handler.removeCallbacksAndMessages(null);
        diagnostics.stopPassiveProbe();
        bluetoothState.stop();
        if (!hasBackgroundUpdate()) {
            closeUpdateRepositories();
        } else {
            AppSessionLog.event("ACTUALIZACIÓN", "Pantalla destruida; la descarga conserva sus repositorios hasta terminar");
        }
        if (radarSpeech != null) radarSpeech.close();
        oemRadio.stop();
        vehicleData.stop();
        if (usbDiagnostics != null) usbDiagnostics.close();
        if (whereAmI != null) whereAmI.close();
        if (trafficIncidents != null) trafficIncidents.close();
        if (tomTomRoadData != null) tomTomRoadData.close();
        mapExecutor.shutdownNow();
        super.onDestroy();
    }

    private boolean beginBackgroundUpdate(String label) {
        if (UpdateProgressStore.begin(getApplicationContext(), label)) {
            BackgroundUpdateScheduler.schedule(getApplicationContext(), label,
                    gps == null ? null : gps.getLastLocation());
            AppSessionLog.event("ACTUALIZACIÓN", label + " iniciada; puede continuar en segundo plano");
            return true;
        }
        toast("Ya hay una actualización en curso; espera a que termine antes de iniciar otra");
        return false;
    }

    private void resumeInterruptedUpdate() {
        boolean internet = (speedLimits != null && speedLimits.isInternetAvailable())
                || (dgtSpeeds != null && dgtSpeeds.isInternetAvailable())
                || (radars != null && radars.isInternetAvailable())
                || (fuelStations != null && fuelStations.isInternetAvailable());
        if (!internet) {
            // Keep the persisted operation untouched. A later visible session with connectivity
            // will try again instead of silently losing the user's explicit update.
            interruptedUpdateChecked = false;
            return;
        }
        String operation = UpdateProgressStore.consumeInterruptedOperation(getApplicationContext());
        if (operation.isEmpty()) return;
        AppSessionLog.event("ACTUALIZACIÓN", "Reanudando tras cierre del proceso · " + operation);
        toast("Reanudando la actualización que quedó interrumpida");
        if (operation.startsWith("Todas las fuentes")) updateAllSources();
        else if (operation.startsWith("Gasolineras")) updateSingleFuel();
        else if (operation.startsWith("Radares DGT · ")) {
            updateRadarsFromInternet(operation.substring(operation.lastIndexOf('·') + 1).trim());
        } else if (operation.startsWith("Radares DGT")) updateSingleRadars();
        else if (operation.startsWith("Límites DGT")) updateSingleDgt();
        else if (operation.startsWith("Zonas INVIVE")) updateSingleInvive();
        else if (operation.startsWith("Límites OSM e INVIVE · ")) {
            updateSpeedLimitsFromInternet(operation.substring(operation.lastIndexOf('·') + 1).trim());
        } else if (operation.startsWith("OSM")) updateSingleOsm();
    }

    private boolean hasBackgroundUpdate() {
        return UpdateProgressStore.isRunning(getApplicationContext());
    }

    private void completeBackgroundUpdate() {
        BackgroundUpdateScheduler.cancel(getApplicationContext());
        UpdateProgressStore.finish(getApplicationContext(), "Actualización", "Actualización terminada");
        if (foreground) return;
        fuelStations.stop();
        speedLimits.stop();
        dgtSpeeds.stop();
        radars.stop();
        invive.stop();
        AppSessionLog.event("ACTUALIZACIÓN", "Trabajo en segundo plano terminado");
        if (isDestroyed()) closeUpdateRepositories();
    }

    private void closeUpdateRepositories() {
        fuelStations.close();
        speedLimits.close();
        dgtSpeeds.close();
        radars.close();
        invive.close();
    }

    private void buildUi() {
        drivingViewActive = false;
        roleLabels.clear();
        roleHints.clear();
        root = vertical();
        root.setBackgroundColor(BG);
        root.setPadding(0, 0, 0, 0);
        FrameLayout screen = new FrameLayout(this);
        screen.addView(root, frameLp(-1, -1, Gravity.CENTER));
        setContentView(screen);
        root.addView(header(), lp(-1, dp(74)));
        LinearLayout content = vertical();
        content.setPadding(dp(10), dp(10), dp(10), 0);
        root.addView(content, lp(-1, 0, 1));
        LinearLayout upper = horizontal();
        // The former full-height role menu consumed the clearest part of the dashboard.
        // Its actions remain available from the compact MENU button in this replacement panel.
        upper.addView(boardSummaryPanel(), lp(dp(235), -1));
        upper.addView(dashboardUpper(), lp(0, -1, 1));
        content.addView(upper, lp(-1, 0, 1));
        content.addView(dashboardLower(), lp(-1, dp(190)));
        statusBar = horizontal();
        statusBar.setGravity(Gravity.CENTER_VERTICAL);
        statusBar.setBackground(statusBg());
        statusBar.setPadding(dp(8), dp(5), dp(8), dp(5));
        statusBar.setOnClickListener(v -> diagnosticModal());
        LinearLayout.LayoutParams statusParams = lp(-1, dp(60));
        statusParams.setMargins(dp(10), dp(3), dp(10), dp(7));
        root.addView(statusBar, statusParams);
        automaticUpdatePanel = buildAutomaticUpdatePanel();
        drivingOverlay = new DrivingDashboardView(this);
        drivingOverlay.setMediaCommandListener(command -> {
            if (mediaBridge == null || !mediaBridge.enqueueMediaCommand(command))
                toast("Bridge multimedia no disponible");
        });
        drivingSign = new SpeedLimitView(this, TEXT, Color.rgb(225, 38, 38), MUTED);
        drivingSign.aura = true;
        drivingRadar = new RadarNoticeView(this, TEXT, BLUE, MUTED);
        drivingInvive = new InviveNoticeView(this, TEXT, BLUE, MUTED, ACCENT);
        drivingIncident = new TrafficIncidentNoticeView(this);
        drivingRadar.setVisibility(View.GONE);
        drivingInvive.setVisibility(View.GONE);
        drivingIncident.setVisibility(View.GONE);
        ImageView drivingAndroidAuto = new ImageView(this);
        drivingAndroidAuto.setImageResource(R.drawable.ic_role_android_auto);
        drivingAndroidAuto.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        drivingAndroidAuto.setPadding(dp(11), dp(9), dp(11), dp(9));
        drivingAndroidAuto.setBackground(slotBg());
        drivingAndroidAuto.setContentDescription("Abrir Android Auto");
        drivingAndroidAuto.setOnClickListener(v -> launchRole("auto"));
        drivingAndroidAuto.setOnLongClickListener(v -> {
            appPicker("auto", "Android Auto / S-Play");
            return true;
        });
        TextView drivingMenu = txt("☰", 26, TEXT, true);
        drivingMenu.setGravity(Gravity.CENTER);
        drivingMenu.setContentDescription("Abrir menú iDrive");
        drivingMenu.setOnClickListener(v -> mainMenuModal());
        drivingOverlay.setWhereAmIClickListener(v -> openCurrentPositionInMaps());
        drivingOverlay.attach(drivingSign, drivingRadar, drivingInvive, drivingIncident, drivingAndroidAuto,
                drivingMenu);
        drivingOverlay.setVisibility(View.GONE);
        screen.addView(drivingOverlay, frameLp(-1, -1, Gravity.CENTER));
        modeShortcut = txt("⇄", 23, TEXT, true);
        modeShortcut.setGravity(Gravity.CENTER);
        modeShortcut.setBackground(slotBg());
        modeShortcut.setContentDescription("Cambiar entre reposo y modo conducción");
        modeShortcut.setOnClickListener(v -> {
            manualDrivingOverride = !drivingViewActive;
            setDrivingView(manualDrivingOverride);
            modeShortcut.setText(drivingViewActive ? "⌂" : "▶");
            modeShortcut.setContentDescription(drivingViewActive
                    ? "Volver a pantalla de reposo" : "Abrir modo conducción");
        });
        FrameLayout.LayoutParams modeParams = frameLp(dp(52), dp(52), Gravity.TOP | Gravity.END);
        modeParams.setMargins(0, dp(10), dp(80), 0);
        screen.addView(modeShortcut, modeParams);
    }

    private LinearLayout buildAutomaticUpdatePanel() {
        LinearLayout panel = vertical();
        panel.setPadding(dp(9), dp(5), dp(9), dp(5));
        panel.setBackground(cardBg());
        panel.setVisibility(View.GONE);
        panel.setOnClickListener(v -> {
            AppReleaseUpdateManager updates=new AppReleaseUpdateManager(this);
            if(updates.isReady()) updates.launchInstaller();
        });
        LinearLayout fuelRow = horizontal();
        automaticFuelState = txt("GASOLINERAS", 9, MUTED, true);
        automaticFuelState.setSingleLine(true);
        automaticFuelBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        automaticFuelBar.setMax(100);
        fuelRow.addView(automaticFuelState, lp(dp(230), -1));
        fuelRow.addView(automaticFuelBar, lp(0, -1, 1));
        panel.addView(fuelRow, lp(-1, 0, 1));
        LinearLayout gitRow = horizontal();
        automaticGitState = txt("DATOS GIT", 9, MUTED, true);
        automaticGitState.setSingleLine(true);
        automaticGitBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        automaticGitBar.setMax(100);
        gitRow.addView(automaticGitState, lp(dp(230), -1));
        gitRow.addView(automaticGitBar, lp(0, -1, 1));
        panel.addView(gitRow, lp(-1, 0, 1));
        return panel;
    }

    private void refreshAutomaticUpdateProgress() {
        if (automaticUpdatePanel == null) return;
        AutomaticUpdateStateStore.State fuel = AutomaticUpdateStateStore.read(
                this, AutomaticUpdateStateStore.FUEL);
        AutomaticUpdateStateStore.State git = AutomaticUpdateStateStore.read(
                this, AutomaticUpdateStateStore.GIT);
        boolean visible = !drivingViewActive && (fuel.visible || git.visible);
        automaticUpdatePanel.setVisibility(visible ? View.VISIBLE : View.GONE);
        automaticFuelBar.setVisibility(fuel.visible ? View.VISIBLE : View.INVISIBLE);
        automaticFuelState.setVisibility(fuel.visible ? View.VISIBLE : View.INVISIBLE);
        automaticGitBar.setVisibility(git.visible ? View.VISIBLE : View.INVISIBLE);
        automaticGitState.setVisibility(git.visible ? View.VISIBLE : View.INVISIBLE);
        automaticFuelBar.setProgress(fuel.progress);
        automaticGitBar.setProgress(git.progress);
        automaticFuelState.setText("GASOLINERAS · " + compactProgress(fuel.message));
        AppReleaseUpdateManager appUpdates=new AppReleaseUpdateManager(this);
        automaticGitState.setText((appUpdates.isReady()?"ACTUALIZAR APP · ":"DATOS GIT · ")
                + compactProgress(git.message));
    }

    private static String compactProgress(String value) {
        if (value == null) return "";
        String normalized = value.trim().replaceAll("\\s+", " ");
        return normalized.length() <= 28 ? normalized : normalized.substring(0, 27) + "…";
    }

    private View header() {
        LinearLayout bar = horizontal();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout brand = horizontal();
        brand.setGravity(Gravity.CENTER_VERTICAL);
        headerBrand = new HeaderBrandView(this);
        headerBrand.setContentDescription("BMW iDrive");
        brand.addView(headerBrand, lp(-1, -1));
        brand.setContentDescription("BMW iDrive · abrir menú");
        brand.setOnClickListener(v -> mainMenuModal());
        bar.setBackground(headerBg());
        bar.addView(brand, lp(dp(460), -1));
        LinearLayout middle = vertical();
        middle.setGravity(Gravity.CENTER);
        middle.setPadding(dp(10), 0, dp(10), 0);
        clock = txt("--:--", 34, TEXT, true);
        date = txt("", 13, MUTED, false);
        clock.setGravity(Gravity.CENTER);
        date.setGravity(Gravity.CENTER);
        clock.setSingleLine(true);
        date.setSingleLine(true);
        clock.setIncludeFontPadding(false);
        date.setIncludeFontPadding(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            clock.setAutoSizeTextTypeUniformWithConfiguration(Math.round(px(24)), Math.round(px(34)), 1,
                    TypedValue.COMPLEX_UNIT_PX);
            date.setAutoSizeTextTypeUniformWithConfiguration(Math.round(px(9)), Math.round(px(13)), 1,
                    TypedValue.COMPLEX_UNIT_PX);
        }
        middle.addView(clock);
        middle.addView(date);
        bar.addView(middle, lp(0, -1, 1));
        View oemStatusArea = new View(this);
        oemStatusArea.setContentDescription("Zona reservada para la barra OEM de la unidad");
        bar.addView(oemStatusArea, lp(dp(460), -1));
        return bar;
    }

    private View sideMenu() {
        LinearLayout side = vertical();
        side.setPadding(dp(4), dp(4), dp(10), dp(4));
        side.setBackground(sidePanelBg());
        addMenu(side, "Multimedia", "media", R.drawable.ic_menu_media, true);
        addMenu(side, "Radio", "radio", R.drawable.ic_menu_radio, false);
        addMenu(side, "Navegación", "nav", R.drawable.ic_menu_navigation, false);
        addMenu(side, "Android Auto", "auto", R.drawable.ic_menu_auto, false);
        addMenu(side, "Teléfono", "phone", R.drawable.ic_menu_phone, false);
        View applicationMenu = menuItem("Aplicaciones", R.drawable.ic_menu_apps, false);
        applicationMenu.setOnClickListener(v -> quickAppsModal());
        side.addView(applicationMenu, lp(-1, 0, 1));
        View settings = menuItem("Ajustes", R.drawable.ic_menu_settings, false);
        settings.setOnClickListener(v -> settingsModal());
        side.addView(settings, lp(-1, 0, 1));
        return side;
    }

    private View dashboardUpper() {
        LinearLayout upper = horizontal();

        FrameLayout car = new FrameLayout(this);
        car.setPadding(dp(8), 0, dp(8), 0);
        car.setBackground(carPanelBg());
        ImageView carImage = new ImageView(this);
        carImage.setImageBitmap(decodeSampledResource(R.drawable.bmw_e87_hero_v2, 640, 400));
        carImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
        carImage.setContentDescription("BMW Serie 1 E87 azul marino");
        car.addView(carImage, frameLp(-1, -1, Gravity.CENTER));

        LinearLayout vehicleTitle = vertical();
        vehicleTitle.setPadding(dp(22), dp(18), 0, 0);
        LinearLayout titleLine = horizontal();
        titleLine.addView(txt("BMW ", 26, TEXT, true));
        titleLine.addView(txt("SERIE 1 E87", 26, Color.rgb(52, 103, 166), false));
        vehicleTitle.addView(titleLine);
        vehicleTitle.addView(txt("OEM STYLE", 13, MUTED, false));
        car.addView(vehicleTitle, frameLp(-2, -2, Gravity.TOP | Gravity.START));

        TextView pages = txt("━  ━  ━  ━", 16, ACCENT, true);
        pages.setGravity(Gravity.CENTER);
        car.addView(pages, frameLp(dp(150), dp(30), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        upper.addView(car, lp(0, -1, 1.45f));

        LinearLayout right = vertical();
        right.setPadding(dp(8), 0, 0, 0);
        // The live vehicle gauge gets the full right-hand area.
        right.addView(vehicleWidget(), lp(-1, -1));
        upper.addView(right, lp(0, -1, 1));
        return upper;
    }

    /** Compact board computer replacing the redundant vertical role menu on the home screen. */
    private View boardSummaryPanel() {
        LinearLayout box = card();
        box.setPadding(dp(10), dp(9), dp(10), dp(8));

        LinearLayout heading = horizontal();
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = txt("ORDENADOR DE A BORDO", 12, BLUE, true);
        title.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(title, lp(0, dp(28), 1));
        TextView menuGlyph = txt("☰", 22, BLUE, true);
        menuGlyph.setGravity(Gravity.CENTER);
        menuGlyph.setContentDescription("Abrir menú iDrive");
        menuGlyph.setOnClickListener(v -> mainMenuModal());
        heading.addView(menuGlyph, lp(dp(34), dp(28)));
        box.addView(heading, lp(-1, dp(28)));

        boardSummaryRows = vertical();
        boardSummaryRows.setPadding(0, dp(7), 0, dp(7));
        box.addView(boardSummaryRows, lp(-1, 0, 1));

        TextView menu = txt("☰  MENÚ COMPLETO", 11, BLUE, true);
        menu.setGravity(Gravity.CENTER);
        menu.setBackground(slotBg());
        menu.setContentDescription("Abrir menú completo de iDrive");
        menu.setOnClickListener(v -> mainMenuModal());
        box.addView(menu, lp(-1, dp(34)));
        return box;
    }

    /** Keeps every existing role reachable after the full-height menu is replaced visually. */
    private void mainMenuModal() {
        String[] options = {"Actualizar todo", "Actualizaciones individuales…",
                "Exportar logs", "Exportar menú…"};
        new AlertDialog.Builder(this).setTitle("BMW E87 iDrive")
                .setItems(options, (dialog, which) -> {
                    if (which == 0) updateAllSources();
                    else if (which == 1) individualUpdatesModal();
                    else if (which == 2) exportAllSessionLogs();
                    else exportMenu();
                }).setNegativeButton("CERRAR", null).show();
    }

    private void exportMenu() {
        String[] options = {"Logs de sesión", "Diagnóstico y snapshot", "Radio y CAN",
                "Inventario completo + APK"};
        new AlertDialog.Builder(this).setTitle("Exportar")
                .setItems(options, (dialog, which) -> {
                    if (which == 0) exportAllSessionLogs();
                    else if (which == 1) saveUsbSnapshot();
                    else if (which == 2) requestOemExport(null);
                    else requestFullExport();
                }).setNegativeButton("CERRAR", null).show();
    }

    private void exportAllSessionLogs() {
        if (!usbDiagnostics.hasDirectoryPermission()) {
            exportLogsAfterPicker = true;
            exportOemAfterPicker = false;
            exportFullAfterPicker = false;
            exportSnapshotAfterPicker = false;
            startUsbCaptureAfterPicker = false;
            new AlertDialog.Builder(this).setTitle("Autorizar memoria USB")
                    .setMessage("Selecciona la carpeta de destino. Se copiarán todos los logs de sesión de iDrive "
                            + "que la app conserva, incluidos los archivos recuperados de sesiones anteriores.")
                    .setPositiveButton("SELECCIONAR CARPETA", (d, w) -> selectUsbDirectory(false))
                    .setNegativeButton("CANCELAR", (d, w) -> exportLogsAfterPicker = false)
                    .show();
            return;
        }
        usbDiagnostics.exportSessionLogs(this::usbCallback);
    }

    private View dashboardLower() {
        LinearLayout lower = horizontal();
        lower.setPadding(0, dp(8), 0, 0);
        addLowerCard(lower, fuelWidget(), 1.15f, true, false);
        addLowerCard(lower, mainCard("RADIO", "radio"), 1, false, false);
        addLowerCard(lower, mainCard("ANDROID AUTO", "auto"), .82f, false, false);
        quickGrid = new GridLayout(this);
        quickGrid.setColumnCount(3);
        quickGrid.setRowCount(2);
        quickGrid.setBackground(cardBg());
        quickGrid.setPadding(dp(5), dp(5), dp(5), dp(5));
        // One player spans the former phone card and the shortcut/player region.
        addLowerCard(lower, quickGrid, 2.20f, false, true);
        return lower;
    }

    private View fuelWidget() {
        LinearLayout box = card();
        box.setPadding(dp(8), dp(6), dp(8), dp(5));
        LinearLayout fuelHeader = horizontal();
        fuelHeader.setGravity(Gravity.CENTER_VERTICAL);
        fuelHeading = txt("GASOLINERAS", 12, BLUE, true);
        fuelHeading.setGravity(Gravity.CENTER);
        fuelHeading.setOnClickListener(v -> fuelSettingsModal());
        fuelHeader.addView(fuelHeading, lp(0, dp(18), 1));
        fuelRefresh = txt("↻", 19, BLUE, false);
        fuelRefresh.setGravity(Gravity.CENTER);
        fuelRefresh.setContentDescription("Actualizar precios de gasolineras");
        fuelRefresh.setOnClickListener(v -> refreshFuelNow());
        fuelHeader.addView(fuelRefresh, lp(dp(29), dp(22)));
        box.addView(fuelHeader, lp(-1, dp(22)));
        fuelRows = vertical();
        fuelRows.setGravity(Gravity.CENTER);
        box.addView(fuelRows, lp(-1, 0, 1));
        fuelFooter = txt("GPS · DATOS OFICIALES", 8, MUTED, false);
        fuelFooter.setGravity(Gravity.CENTER);
        fuelFooter.setMaxLines(1);
        fuelFooter.setContentDescription("Última actualización. Tocar para actualizar los precios de gasolineras");
        fuelFooter.setOnClickListener(v -> refreshFuelNow());
        box.addView(fuelFooter, lp(-1, dp(14)));
        box.setOnLongClickListener(v -> { fuelSettingsModal(); return true; });
        refreshFuelWidget(fuelStations.getSnapshot());
        return box;
    }

    private void refreshFuelWidget(FuelStationProvider.Snapshot snapshot) {
        if (snapshot == null || fuelRows == null) return;
        Locale spanish = new Locale("es", "ES");
        fuelHeading.setText(String.format(spanish, "GASOLINERAS · %s",
                snapshot.fuelLabel.toUpperCase(spanish)));
        fuelRows.removeAllViews();
        if (snapshot.cheapest == null || snapshot.nearest == null) {
            TextView state = txt(snapshot.message == null || snapshot.message.isEmpty()
                    ? "Consultando precios…" : snapshot.message, 11, snapshot.loading ? BLUE : MUTED, false);
            state.setGravity(Gravity.CENTER);
            state.setMaxLines(2);
            fuelRows.addView(state, lp(-1, 0, 1));
            TextView configure = txt("Mantén pulsado para configurar", 8, MUTED, false);
            configure.setGravity(Gravity.CENTER);
            fuelRows.addView(configure, lp(-1, dp(18)));
        } else {
            fuelRows.addView(fuelStationRow("MÁS BARATA", snapshot.cheapest, ACCENT), lp(-1, 0, 1));
            fuelRows.addView(fuelStationRow("MÁS CERCANA", snapshot.nearest, BLUE), lp(-1, 0, 1));
        }
        String freshness = snapshot.cached ? "CACHÉ" : "MITECO";
        String updated = compactFuelUpdatedAt(snapshot.updatedAt);
        fuelFooter.setText(String.format(spanish, "↻%s · %d KM · %s · %s",
                updated, snapshot.radiusKm, freshness, fuelStations.networkLabel()));
        if (fuelRefresh != null) {
            fuelRefresh.setText(snapshot.loading ? "…" : "↻");
            fuelRefresh.setTextColor(snapshot.loading ? ACCENT : BLUE);
        }
        maybeShowLowRangePrompt(false);
    }

    private void refreshFuelNow() {
        fuelStations.forceRefresh();
        toast("Actualizando precios sin cerrar la pantalla");
    }

    private String compactFuelUpdatedAt(long timestamp) {
        if (timestamp <= 0L) return "—";
        return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(timestamp));
    }

    private String compactDatasetDate(String value) {
        if (value == null || value.trim().isEmpty()) return "";
        String cleaned = value.trim();
        String[] pieces = cleaned.split("\\s+");
        if (pieces.length >= 2) return " · " + pieces[0] + " " + pieces[1].substring(0, Math.min(5, pieces[1].length()));
        return " · " + cleaned;
    }

    private View fuelStationRow(String kind, FuelStationProvider.Station station, int tone) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(6), dp(2), dp(8), dp(2));
        row.setBackground(fuelRowBg(tone));
        TextView badge = txt("MÁS BARATA".equals(kind) ? "€" : "⌖", 18, tone, true);
        badge.setGravity(Gravity.CENTER);
        row.addView(badge, lp(dp(28), -1));
        LinearLayout copy = vertical();
        copy.setGravity(Gravity.CENTER_VERTICAL);
        copy.setPadding(dp(5), 0, 0, 0);
        TextView label = txt(kind, 9, tone, true);
        TextView name = txt(station.brand, 12, TEXT, false);
        name.setMaxLines(1);
        TextView distance = txt(String.format(new Locale("es", "ES"), "%.1f km",
                station.distanceKm), 14, tone, true);
        // The price has its own full-height column. This avoids the previous
        // baseline alignment with distance and keeps the most relevant value
        // optically centred even when station names have different lengths.
        TextView price = txt(String.format(new Locale("es", "ES"), "%.3f €/L", station.price), 21, TEXT, true);
        price.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        copy.addView(label, lp(-1, dp(13)));
        copy.addView(name, lp(-1, dp(16)));
        copy.addView(distance, lp(-1, dp(20)));
        row.addView(copy, lp(0, -1, 1));
        row.addView(price, lp(dp(118), -1));
        row.setContentDescription(kind + ": " + station.brand + ", " + station.price
                + " euros por litro, " + station.distanceKm + " kilómetros");
        row.setOnClickListener(v -> openStationInMaps(station));
        return row;
    }

    private void openStationInMaps(FuelStationProvider.Station station) {
        String coordinates = String.format(Locale.ROOT, "%.7f,%.7f", station.latitude, station.longitude);
        Intent google = new Intent(Intent.ACTION_VIEW,
                Uri.parse("google.navigation:q=" + Uri.encode(coordinates) + "&mode=d"));
        google.setPackage("com.google.android.apps.maps");
        try {
            startActivity(google);
            AppSessionLog.event("NAVEGACIÓN", "Destino de gasolinera abierto en Google Maps local: "
                    + station.brand);
            return;
        } catch (Exception ignored) {}
        Intent fallback = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q="
                + Uri.encode(coordinates + "(" + station.brand + ")")));
        try {
            startActivity(fallback);
            AppSessionLog.event("NAVEGACIÓN", "Destino abierto mediante geo local: " + station.brand);
        } catch (Exception ignored) {
            AppSessionLog.event("NAVEGACIÓN", "No hay aplicación local capaz de abrir el destino");
            toast("No hay una aplicación de mapas disponible");
        }
    }

    private void maybeShowLowRangePrompt(boolean waitExpired) {
        if (!foreground || lowRangePromptShownThisLaunch || lowRangeDialog != null
                || vehicleData == null || fuelStations == null) return;

        VehicleValue<?> range = vehicleData.get(VehicleField.RANGE);
        if (!range.isAvailable() || !(range.value() instanceof Number)) return;
        double remainingKm = ((Number) range.value()).doubleValue();
        if (!Double.isFinite(remainingKm) || remainingKm < 0d) return;
        if (remainingKm >= LOW_RANGE_PROMPT_THRESHOLD_KM) {
            handler.removeCallbacks(lowRangePromptTimeout);
            lowRangeStationWaitScheduled = false;
            return;
        }

        FuelStationProvider.Snapshot snapshot = fuelStations.getSnapshot();
        boolean hasAnyStation = snapshot != null
                && (isUsableFuelStation(snapshot.cheapest) || isUsableFuelStation(snapshot.nearest));
        if (!hasAnyStation && !waitExpired) {
            if (!lowRangeStationWaitScheduled) {
                lowRangeStationWaitScheduled = true;
                handler.postDelayed(lowRangePromptTimeout, LOW_RANGE_STATION_WAIT_MS);
            }
            return;
        }
        handler.removeCallbacks(lowRangePromptTimeout);
        lowRangeStationWaitScheduled = false;
        showLowRangePrompt(remainingKm, snapshot);
    }

    private boolean isUsableFuelStation(FuelStationProvider.Station station) {
        return station != null && Double.isFinite(station.latitude) && Double.isFinite(station.longitude)
                && station.latitude >= -90d && station.latitude <= 90d
                && station.longitude >= -180d && station.longitude <= 180d
                && Double.isFinite(station.price) && station.price > 0d
                && Double.isFinite(station.distanceKm) && station.distanceKm >= 0d;
    }

    private void showLowRangePrompt(double remainingKm, FuelStationProvider.Snapshot snapshot) {
        if (!foreground || lowRangePromptShownThisLaunch || isFinishing() || isDestroyed()) return;
        lowRangePromptShownThisLaunch = true;

        LinearLayout content = vertical();
        content.setPadding(dp(18), dp(8), dp(18), dp(10));
        TextView warning = txt("TE QUEDAN MENOS DE 150 KM DE AUTONOMÍA", 25, ACCENT, true);
        warning.setGravity(Gravity.CENTER);
        warning.setMaxLines(2);
        content.addView(warning, lp(-1, dp(74)));
        TextView question = txt(String.format(new Locale("es", "ES"),
                "Autonomía actual: %.0f km\n¿A qué gasolinera deseas ir?", remainingKm), 20, TEXT, true);
        question.setGravity(Gravity.CENTER);
        content.addView(question, lp(-1, dp(68)));

        FuelStationProvider.Station cheapest = snapshot == null ? null : snapshot.cheapest;
        FuelStationProvider.Station nearest = snapshot == null ? null : snapshot.nearest;
        String fuelLabel = snapshot == null || snapshot.fuelLabel == null
                ? "DIÉSEL" : snapshot.fuelLabel.toUpperCase(new Locale("es", "ES"));
        Button cheapestButton = lowRangeStationButton("MÁS BARATA · " + fuelLabel,
                cheapest, Color.rgb(62, 196, 119));
        Button nearestButton = lowRangeStationButton("MÁS CERCANA · " + fuelLabel, nearest, BLUE);
        content.addView(cheapestButton, lp(-1, 0, 1));
        View gap = new View(this);
        content.addView(gap, lp(1, dp(8)));
        content.addView(nearestButton, lp(-1, 0, 1));

        if (!isUsableFuelStation(cheapest) && !isUsableFuelStation(nearest)) {
            TextView unavailable = txt("No hay ubicación o precios de gasolineras disponibles ahora.",
                    15, MUTED, false);
            unavailable.setGravity(Gravity.CENTER);
            content.addView(unavailable, lp(-1, dp(42)));
        }

        Button cancel = dialogButton("CANCELAR");
        cancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        cancel.setTextColor(TEXT);
        cancel.setMinHeight(dp(58));
        cancel.setBackground(lowRangeButtonBackground(MUTED));
        content.addView(cancel, lp(-1, dp(60)));

        AlertDialog dialog = new AlertDialog.Builder(this).setView(content).create();
        lowRangeDialog = dialog;
        cancel.setOnClickListener(v -> dialog.dismiss());
        cheapestButton.setOnClickListener(v -> {
            if (!isUsableFuelStation(cheapest)) return;
            dialog.dismiss();
            openStationInMaps(cheapest);
        });
        nearestButton.setOnClickListener(v -> {
            if (!isUsableFuelStation(nearest)) return;
            dialog.dismiss();
            openStationInMaps(nearest);
        });
        dialog.setOnDismissListener(ignored -> lowRangeDialog = null);
        showSized(dialog, .72f, .82f);
        AppSessionLog.event("AUTONOMÍA", String.format(Locale.ROOT,
                "Aviso bajo umbral: %.0f km · barata=%s · cercana=%s", remainingKm,
                isUsableFuelStation(cheapest) ? cheapest.brand : "no disponible",
                isUsableFuelStation(nearest) ? nearest.brand : "no disponible"));
    }

    private Button lowRangeStationButton(String label, FuelStationProvider.Station station, int tone) {
        Button button = dialogButton("");
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        button.setTextColor(TEXT);
        button.setPadding(dp(12), dp(8), dp(12), dp(8));
        button.setMinHeight(dp(104));
        if (!isUsableFuelStation(station)) {
            button.setText(label + "\nSin datos disponibles");
            button.setTextColor(MUTED);
            button.setEnabled(false);
            button.setBackground(lowRangeButtonBackground(MUTED));
            return button;
        }
        Locale spanish = new Locale("es", "ES");
        String name = station.brand == null || station.brand.trim().isEmpty()
                ? "Gasolinera" : station.brand.trim();
        button.setText(String.format(spanish, "%s\n%s\n%.3f €/L · %.1f km",
                label, name, station.price, station.distanceKm));
        button.setContentDescription(String.format(spanish, "%s, %s, %.3f euros por litro, %.1f kilómetros",
                label, name, station.price, station.distanceKm));
        button.setBackground(lowRangeButtonBackground(tone));
        return button;
    }

    private GradientDrawable lowRangeButtonBackground(int tone) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.rgb(7, 20, 32));
        background.setCornerRadius(dp(12));
        background.setStroke(dp(2), tone);
        return background;
    }

    private void addLowerCard(LinearLayout row, View card, float weight, boolean first, boolean last) {
        LinearLayout.LayoutParams params = lp(0, -1, weight);
        params.setMargins(first ? 0 : dp(3), 0, last ? 0 : dp(3), 0);
        row.addView(card, params);
    }


    private View vehicleWidget() {
        LinearLayout box = card();
        LinearLayout title = horizontal();
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.addView(txt("VÍA Y AVISOS", 13, BLUE, true), lp(0, -1, 1));
        speedSource = txt("GPS · esperando señal", 9, MUTED, false);
        speedSource.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        title.addView(speedSource, lp(dp(155), -1));
        title.setOnClickListener(v -> vehicleModal());
        box.addView(title, lp(-1, dp(34)));
        LinearLayout content = horizontal();
        vehicleNoticeContent = content;
        gaugeHome = box;
        // The home screen is the resting view. Speed belongs in the driving cluster.
        speedGauge = null;

        LinearLayout limitColumn = vertical();
        limitColumn.setGravity(Gravity.CENTER_HORIZONTAL);
        limitColumn.setPadding(dp(4), dp(2), dp(2), dp(2));
        speedLimitTitle = txt("LÍMITE DE LA VÍA", 10, BLUE, true);
        speedLimitTitle.setGravity(Gravity.CENTER);
        limitColumn.addView(speedLimitTitle, lp(-1, dp(25)));
        speedLimitView = new SpeedLimitView(this, TEXT, Color.rgb(225, 38, 38), MUTED);
        speedLimitView.setContentDescription("Límite de velocidad obtenido de una fuente de mapa");
        limitColumn.addView(speedLimitView, lp(dp(130), dp(130)));
        speedLimitState = txt("Sin fuente de mapa", 9, MUTED, false);
        speedLimitState.setGravity(Gravity.CENTER);
        speedLimitState.setMaxLines(2);
        limitColumn.addView(speedLimitState, lp(-1, dp(32)));
        content.addView(limitColumn, lp(0, -1, 1));
        // Keep the dial and road sign in the upper row. A radar notice needs a full-width
        // row below them; the former narrow column made its distance and approach state unreadable.
        box.addView(content, lp(-1, dp(190)));
        radarNoticeView = new RadarNoticeView(this, TEXT, BLUE, MUTED);
        radarNoticeView.setContentDescription("Aviso local de radar fijo o de tramo");
        radarNoticeView.setVisibility(View.GONE);
        box.addView(radarNoticeView, lp(-1, dp(112)));
        inviveNoticeView = new InviveNoticeView(this, TEXT, BLUE, MUTED, ACCENT);
        inviveNoticeView.setContentDescription("Aviso de zona INVIVE de vigilancia de velocidad");
        inviveNoticeView.setVisibility(View.GONE);
        box.addView(inviveNoticeView, lp(-1, dp(112)));
        speedLimitUpdateInfo = txt("Base local incluida", 9, MUTED, false);
        speedLimitUpdateInfo.setGravity(Gravity.CENTER);
        speedLimitUpdateInfo.setMaxLines(2);
        box.addView(speedLimitUpdateInfo, lp(-1, dp(30)));
        box.setOnLongClickListener(v -> { vehicleModal(); return true; });
        speedLimitView.setLimit(null);
        return box;
    }

    private View mainCard(String title, String role) {
        LinearLayout box = card();
        box.setGravity(Gravity.CENTER);
        TextView heading = txt(title, 12, BLUE, true);
        heading.setGravity(Gravity.CENTER);
        TextView value = txt("Sin configurar", 15, TEXT, false);
        value.setGravity(Gravity.CENTER);
        value.setMaxLines(2);
        if (!"phone".equals(role)) roleLabels.put(role, value);
        TextView hint = txt("Mantener para asignar", 9, MUTED, false);
        hint.setGravity(Gravity.CENTER);
        roleHints.put(role, hint);
        box.addView(heading);

        if ("nav".equals(role)) {
            NavigationPreviewView map = new NavigationPreviewView(this);
            box.addView(map, lp(-1, 0, .82f));
            box.addView(value, lp(-1, 0, .24f));
        } else if ("radio".equals(role)) {
            LinearLayout tuner = vertical();
            tuner.setGravity(Gravity.CENTER);
            radioBand = txt("RADIO", 12, MUTED, true);
            radioBand.setGravity(Gravity.START);
            radioStation = txt("—", 28, TEXT, false);
            radioStation.setGravity(Gravity.CENTER);
            radioStation.setMaxLines(2);
            tuner.addView(radioBand, lp(-1, dp(24)));
            tuner.addView(radioStation, lp(-1, 0, 1));
            box.addView(tuner, lp(-1, 0, .72f));
            radioDetail = value;
            box.addView(value, lp(-1, 0, .34f));
        } else if ("phone".equals(role)) {
            phoneDevice = value;
            LinearLayout phone = horizontal();
            phone.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout details = vertical();
            details.setGravity(Gravity.CENTER);
            details.addView(value);
            phoneConnection = txt("Comprobando Bluetooth…", 10, MUTED, false);
            phoneConnection.setGravity(Gravity.CENTER);
            phoneConnection.setMaxLines(2);
            details.addView(phoneConnection);
            phone.addView(details, lp(0, -1, 1));
            ImageView bluetooth = new ImageView(this);
            bluetooth.setImageResource(R.drawable.ic_role_bluetooth);
            bluetooth.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            phone.addView(bluetooth, lp(dp(72), -1));
            box.addView(phone, lp(-1, 0, 1));
        } else {
            ImageView androidAuto = new ImageView(this);
            androidAuto.setImageResource(R.drawable.ic_role_android_auto);
            androidAuto.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            androidAuto.setPadding(dp(8), dp(5), dp(8), 0);
            box.addView(androidAuto, lp(-1, 0, .75f));
            box.addView(value, lp(-1, 0, .32f));
        }
        box.addView(hint);
        box.setOnClickListener(v -> launchRole(role));
        box.setOnLongClickListener(v -> { appPicker(role, title); return true; });
        return box;
    }

    private void refreshAll() {
        refreshQuick();
        refreshVehicle();
        refreshStatus();
        refreshPhoneWidget(bluetoothState.getState());
        for (String role : AppRepository.ROLES) {
            TextView text = roleLabels.get(role);
            if (text != null) text.setText(roleDisplay(role));
            TextView hint = roleHints.get(role);
            if (hint != null) {
                if ("phone".equals(role)) {
                    hint.setText(apps.getPackage(role) == null
                            ? "Mantener para asignar teléfono"
                            : "Tocar para abrir teléfono · mantener para cambiar");
                } else if ("radio".equals(role)) {
                    hint.setText(apps.getPackage(role) == null ? "Mantener para asignar radio"
                            : "Tocar para abrir radio · mantener para cambiar");
                } else {
                    hint.setText(apps.getPackage(role) == null ? "Mantener para asignar"
                            : "Tocar para abrir · mantener para cambiar");
                }
            }
        }
        refreshRadioWidget();
    }

    private void refreshRadioWidget() {
        if (radioBand == null || radioStation == null || radioDetail == null) return;
        String packageName = apps.getPackage("radio");
        if (packageName == null) {
            radioBand.setText("RADIO");
            radioStation.setText("—");
            radioStation.setTextColor(TEXT);
            radioStation.setOnClickListener(null);
            radioStation.setContentDescription("Radio sin configurar");
            radioDetail.setText("Sin configurar");
            return;
        }
        JancarRadioProvider.Snapshot oem = oemRadio.snapshot();
        if (oem.available && "com.jancar.radio".equals(packageName)) {
            radioBand.setText(oem.band);
            radioStation.setText(oem.station);
            radioStation.setTextColor(BLUE);
            radioStation.setOnClickListener(v -> launchRole("radio"));
            radioStation.setContentDescription("Frecuencia OEM publicada: " + oem.station);
            radioDetail.setText(oem.detail);
            return;
        }
        radioBand.setText("RADIO");
        radioStation.setText("▶");
        radioStation.setTextColor(ACCENT);
        radioStation.setContentDescription("Abrir radio " + apps.label(packageName));
        radioStation.setOnClickListener(v -> launchRole("radio"));
        radioDetail.setText("Toca ▶ para abrir " + apps.label(packageName));
    }

    private String radioBand(String publishedText) {
        String normalized = publishedText == null ? "" : publishedText.toUpperCase(Locale.ROOT);
        if (normalized.contains("DAB")) return "DAB";
        if (normalized.contains(" FM") || normalized.startsWith("FM") || normalized.contains("MHZ")) return "FM";
        if (normalized.contains(" AM") || normalized.startsWith("AM") || normalized.contains("KHZ")) return "AM";
        return "RADIO · EN DIRECTO";
    }

    private void refreshPhoneWidget(BluetoothDeviceProvider.State state) {
        if (state == null || phoneDevice == null || phoneConnection == null) return;
        phoneDevice.setText(state.terminalName);
        phoneDevice.setTextColor(state.connected ? BLUE : TEXT);
        phoneConnection.setText(state.detail);
        phoneConnection.setTextColor(state.connected ? BLUE : MUTED);
    }

    private String roleDisplay(String role) {
        String pkg = apps.getPackage(role);
        return pkg == null ? "Sin configurar" : apps.label(pkg);
    }

    private void refreshQuick() {
        if (quickGrid == null) return;
        if (bridgeMediaCapturedAt > 0L && android.os.SystemClock.elapsedRealtime()
                - bridgeMediaCapturedAt > 20_000L) {
            bridgeMediaCapturedAt = 0L;
            bridgeMediaTitle = "";
            currentMediaArtwork = null;
            if (drivingOverlay != null) drivingOverlay.mediaTrack(null, null, null, null);
            AppSessionLog.event("MULTIMEDIA", "Bridge sin respuesta durante 20 segundos");
        }
        renderBridgeMediaCard();
    }

    /** Recovered home player card, fed by the phone's local media bridge. */
    private void renderBridgeMediaCard() {
        boolean hasTrack = bridgeMediaTitle != null && !bridgeMediaTitle.trim().isEmpty();
        String signature = bridgeMediaTitle + "\u0000" + bridgeMediaArtist + "\u0000"
                + bridgeMediaAlbum + "\u0000"
                + (currentMediaArtwork == null ? -1 : currentMediaArtwork.getGenerationId());
        if (signature.equals(homeTrackSignature) && homeMediaProgress != null) {
            updateBridgeMediaProgress();
            if (homeMediaState != null) homeMediaState.setText(!hasTrack ? "ESPERANDO REPRODUCCIÓN"
                    : bridgeMediaPlaying ? "REPRODUCIENDO" : "EN PAUSA");
            return;
        }
        homeTrackSignature = signature;
        quickGrid.removeAllViews();
        LinearLayout panel = card();
        panel.setOrientation(LinearLayout.HORIZONTAL);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setPadding(dp(8), dp(8), dp(10), dp(8));
        ImageView artwork = new ImageView(this);
        artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (currentMediaArtwork != null && !currentMediaArtwork.isRecycled()) {
            artwork.setImageBitmap(currentMediaArtwork);
        } else {
            artwork.setImageResource(R.drawable.ic_menu_media);
            artwork.setColorFilter(Color.rgb(90, 170, 225));
            artwork.setPadding(dp(12), dp(12), dp(12), dp(12));
        }
        artwork.setBackground(slotBg());
        artwork.setContentDescription("Carátula del álbum");
        panel.addView(artwork, lp(dp(144), dp(144)));

        LinearLayout details = vertical();
        details.setGravity(Gravity.CENTER_VERTICAL);
        details.setPadding(dp(12), 0, 0, 0);
        TextView title = txt(hasTrack ? bridgeMediaTitle : "Sin reproducción", 24, TEXT, true);
        title.setMaxLines(2); title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView artist = txt(!hasTrack ? "MÚSICA" : bridgeMediaArtist.isEmpty()
                ? "Artista no publicado" : bridgeMediaArtist, 20, BLUE, true);
        artist.setSingleLine(true); artist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        String albumText = !hasTrack ? "Conecta el teléfono y reproduce música"
                : bridgeMediaAlbum.isEmpty() ? "" : bridgeMediaAlbum;
        TextView album = txt(albumText, 14, MUTED, false);
        album.setSingleLine(true); album.setEllipsize(android.text.TextUtils.TruncateAt.END);
        details.addView(artist, lp(-1, dp(27)));
        details.addView(title, lp(-1, dp(60)));
        details.addView(album, lp(-1, dp(22)));

        LinearLayout progressRow = horizontal();
        progressRow.setGravity(Gravity.CENTER_VERTICAL);
        homeMediaProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        homeMediaProgress.setMax(1000);
        homeMediaProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(BLUE));
        homeMediaProgress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(36, 54, 68)));
        progressRow.addView(homeMediaProgress, lp(0, dp(7), 1));
        homeMediaTime = txt("—", 14, TEXT, true);
        homeMediaTime.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        progressRow.addView(homeMediaTime, lp(dp(68), dp(24)));
        details.addView(progressRow, lp(-1, dp(24)));
        updateBridgeMediaProgress();

        LinearLayout status = horizontal();
        status.setGravity(Gravity.CENTER_VERTICAL);
        homeMediaState = txt(!hasTrack ? "ESPERANDO REPRODUCCIÓN"
                : bridgeMediaPlaying ? "REPRODUCIENDO" : "EN PAUSA", 12, BLUE, true);
        status.addView(homeMediaState, lp(0, dp(18), 1));
        details.addView(status, lp(-1, dp(19)));

        panel.addView(details, lp(0, -1, 1));
        panel.setContentDescription(hasTrack ? "Reproduciendo " + bridgeMediaTitle + " · " + bridgeMediaArtist
                + (bridgeMediaAlbum.isEmpty() ? "" : " · " + bridgeMediaAlbum) : "Reproductor sin música");
        panel.setOnClickListener(v -> launchRole("media"));
        GridLayout.LayoutParams params = new GridLayout.LayoutParams();
        params.width = 0; params.height = 0;
        params.columnSpec = GridLayout.spec(0, 3, 1f);
        params.rowSpec = GridLayout.spec(0, 2, 1f);
        params.setMargins(dp(2), dp(2), dp(2), dp(2));
        quickGrid.addView(panel, params);
    }

    private void updateBridgeMediaProgress() {
        long position = bridgeMediaPositionMs;
        if (bridgeMediaPlaying) position += Math.max(0L,
                android.os.SystemClock.elapsedRealtime() - bridgeMediaCapturedAt);
        if (homeMediaProgress != null) homeMediaProgress.setProgress(bridgeMediaDurationMs > 0
                ? (int) Math.min(1000d, (double) position * 1000d / bridgeMediaDurationMs) : 0);
        if (homeMediaTime != null) {
            long seconds = bridgeMediaDurationMs > 0 ? Math.max(0L,
                    (bridgeMediaDurationMs - Math.min(position, bridgeMediaDurationMs) + 999L) / 1000L) : -1L;
            homeMediaTime.setText(seconds < 0 ? "—" : String.format(Locale.ROOT,
                    "−%d:%02d", seconds / 60, seconds % 60));
        }
    }

    private void refreshVehicle() {
        VehicleValue<?> speed = vehicleData.get(VehicleField.SPEED);
        {
            Double speedValue = speed.isAvailable() && speed.value() instanceof Number
                    ? ((Number) speed.value()).doubleValue() : null;
            if (speedGauge != null) speedGauge.setSpeed(speedValue);
            if (drivingOverlay != null) drivingOverlay.readings(speedValue,
                    boardSummaryValue(VehicleField.RANGE), boardSummaryValue(VehicleField.CONSUMPTION),
                    boardSummaryValue(VehicleField.EXTERIOR_TEMPERATURE));
            // Gear is still an historical/stale CAN observation on this unit. Do not paint
            // P/R/N as current until a live source is validated in a guided test.
            if (speedGauge != null) speedGauge.setGear(null);
            if (speedSource != null) {
                speedSource.setText(speedValue == null
                        ? "GPS · sin señal" : "Fuente " + shortSource(speed.source()));
                speedSource.setTextColor(speedValue == null ? MUTED : BLUE);
            }
        }
        refreshBoardSummaryRows();
        maybeShowLowRangePrompt(false);
        if (speedLimitView != null) {
            // GPS supplies position and speed, not the legal limit of the current road.
            // Until a map source publishes maxspeed, keep the sign visibly unavailable.
            refreshSpeedLimitWidget();
            refreshRadarWidget();
        }
    }

    /**
     * Several passive OEM callbacks can arrive in one frame. Coalescing their
     * presentation work protects the RK3326 UI thread without delaying a real
     * status change by more than a fraction of a second.
     */
    private void scheduleVehicleRefresh() {
        if (!foreground || vehicleRefreshQueued) return;
        vehicleRefreshQueued = true;
        handler.postDelayed(() -> {
            vehicleRefreshQueued = false;
            if (!foreground) return;
            refreshVehicle();
            refreshStatus();
        }, 150L);
    }

    /** Loads only the visual road window off the UI thread; the speed matcher remains independent. */
    private void requestMapRoads(Location location) {
        requestMapRoads(location, false);
    }

    private void requestMapRoads(Location location, boolean force) {
        if (location == null || speedLimits == null || isDestroyed() || mapExecutor.isShutdown()) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (!force && lastMapRoadCenter != null && lastMapRoadCenter.distanceTo(location) < 160f
                && now - lastMapRoadRequestAt < 3_000L) return;
        if (mapLoadRunning) {
            pendingMapLocation = new Location(location);
            return;
        }
        lastMapRoadCenter = new Location(location);
        lastMapRoadRequestAt = now;
        final long request = ++mapRoadRequestSequence;
        final Location copy = new Location(location);
        final SpeedLimitRepository.Match mapRoad = drivingContext.snapshot().road;
        mapLoadRunning = true;
        mapExecutor.execute(() -> {
          final long startedAt = android.os.SystemClock.elapsedRealtime();
          try {
            boolean reload = mapGeometryInvalidated || cachedMapCenter == null
                    || cachedMapCenter.distanceTo(copy) > 300f
                    || startedAt - cachedMapAt > 60_000L;
            if (reload) {
                mapGeometryInvalidated = false;
                java.util.List<OfflineRoadMapView.Road> loaded = speedLimits.nearbyMapRoads(copy);
                // An empty/transient read must not erase a still relevant visible window.
                if (!loaded.isEmpty() || cachedMapCenter == null
                        || cachedMapCenter.distanceTo(copy) > 500f) {
                    cachedMapRoads = loaded;
                    cachedMapCenter = new Location(copy);
                }
                cachedMapAt = startedAt;
                AppSessionLog.event("MAPA", "Ventana local · vías=" + loaded.size()
                        + " · consulta_ms=" + (android.os.SystemClock.elapsedRealtime() - startedAt));
            }
            final java.util.List<OfflineRoadMapView.Road> roads = cachedMapRoads;
            java.util.List<OfflineRoadMapView.Radar> mapRadars = radars.nearbyMapRadars(copy);
            java.util.List<OfflineRoadMapView.Incident> mapIncidents =
                    trafficIncidents.mapIncidents(copy,
                            mapRoad == null ? "" : mapRoad.roadRef,
                            mapRoad == null ? "" : mapRoad.roadName);
            java.util.List<OfflineRoadMapView.TrafficFlow> mapTrafficFlows =
                    tomTomRoadData == null ? java.util.Collections.emptyList()
                            : tomTomRoadData.mapFlows();
            java.util.List<FuelStationProvider.Station> fuelMapSource =
                    fuelStations.mapStations(copy, 18,
                            (int) DrivingFuelStationPolicy.DRIVING_RADIUS_KM);
            FuelStationProvider.Snapshot fuelSnapshot = fuelStations.getSnapshot();
            FuelStationProvider.Station mapCheapest = null;
            for (FuelStationProvider.Station station : fuelMapSource) {
                if (mapCheapest == null || station.price < mapCheapest.price
                        || (station.price == mapCheapest.price
                        && station.distanceKm < mapCheapest.distanceKm)) mapCheapest = station;
            }
            String cheapestId = mapCheapest == null ? "" : mapCheapest.id;
            java.util.ArrayList<OfflineRoadMapView.FuelStation> mapFuel =
                    new java.util.ArrayList<>();
            for (FuelStationProvider.Station station : fuelMapSource) {
                mapFuel.add(new OfflineRoadMapView.FuelStation(station.id, station.latitude,
                        station.longitude, station.price, station.id.equals(cheapestId)));
            }
            FuelStationProvider.Station contextual =
                    DrivingFuelStationPolicy.select(copy, fuelMapSource);
            String fuelLabel = "Diésel";
            boolean stalePrice = fuelSnapshot == null || fuelSnapshot.updatedAt <= 0L
                    || System.currentTimeMillis() - fuelSnapshot.updatedAt
                    > 36L * 60L * 60L * 1000L;
            runOnUiThread(() -> {
                if (request != mapRoadRequestSequence || drivingOverlay == null) return;
                drivingOverlay.mapRoads(roads);
                drivingOverlay.mapRadars(mapRadars);
                drivingOverlay.mapIncidents(mapIncidents);
                drivingOverlay.mapTrafficFlows(mapTrafficFlows);
                drivingOverlay.mapFuelStations(mapFuel);
                drivingOverlay.contextualFuelStation(contextual, fuelLabel,
                        contextual != null && contextual.id.equals(cheapestId), stalePrice);
            });
          } catch (RuntimeException error) {
            AppSessionLog.event("MAPA", "Carga local fallida · " + error.getClass().getSimpleName());
          } finally {
            runOnUiThread(() -> {
                mapLoadRunning = false;
                Location next = pendingMapLocation;
                pendingMapLocation = null;
                if (next != null && foreground && !isDestroyed()) requestMapRoads(next, true);
            });
          }
        });
    }

    private void refreshSpeedLimitWidget() {
        if (speedLimitView == null || speedLimits == null || gps == null) return;
        DrivingContext.Snapshot context = drivingContext.snapshot();
        Location currentLocation = context.location != null ? context.location : gps.getLastLocation();
        SpeedResolutionCoordinator.Result resolved = speedResolver.resolve(currentLocation);
        SpeedLimitRepository.Match match = resolved.match;
        if (match == null && canKeepDisplayedSpeedLimit(currentLocation)) {
            match = lastDisplayedSpeedLimitMatch;
            resolved = new SpeedResolutionCoordinator.Result(match, false, false,
                    "GRACIA_UI_LECTURA_ASINCRONA");
        } else if (match != null) {
            lastDisplayedSpeedLimitMatch = match;
            lastDisplayedSpeedLimitLocation = currentLocation == null
                    ? null : new Location(currentLocation);
            lastDisplayedSpeedLimitAt = android.os.SystemClock.elapsedRealtime();
        }
        RadarRepository.Alert radarFallback = activeRadarAlert;
        boolean radarRoadConfirmed = radarFallback != null
                && radarFallback.trajectoryConfirmed
                && radarFallback.cameraLimitKmh != null
                && radarFallback.distanceMeters <= RadarRepository.alertDistanceForSpeed(
                currentLocation == null || !currentLocation.hasSpeed() ? null
                        : currentLocation.getSpeed() * 3.6d)
                && radarRoadMatches(radarFallback.road, match);
        // A confirmed camera on this carriageway is a direct, local observation of the
        // enforced speed. Do not leave a contradictory OSM/DGT/TomTom value on the main sign.
        // Keep the override tied to the same road code and active approach window.
        boolean radarLimitFallback = radarRoadConfirmed && (match == null
                || !match.exact || !java.util.Objects.equals(match.limitKmh,
                radarFallback.cameraLimitKmh));
        if (radarLimitFallback) {
            String roadRef = radarFallback.road == null ? "" : radarFallback.road;
            match = new SpeedLimitRepository.Match(radarFallback.cameraLimitKmh,
                    radarFallback.distanceMeters, radarFallback.updatedAt,
                    radarFallback.province, true,
                    resolved.match == null ? "" : resolved.match.roadClass,
                    resolved.match == null ? null : resolved.match.osmId,
                    resolved.match == null ? Double.NaN : resolved.match.headingDifferenceDegrees,
                    resolved.match == null ? Double.NaN : resolved.match.roadBearingDegrees,
                    resolved.match == null ? Double.NaN : resolved.match.alongMeters,
                    roadRef, resolved.match == null ? "" : resolved.match.roadName);
        }
        if (speedLimitTitle != null) {
            speedLimitTitle.setText(radarLimitFallback ? "LÍMITE RADAR" : "LÍMITE DE LA VÍA");
        }
        drivingContext.road(match);
        SpeedResolutionCoordinator.Result displayedResolution = radarLimitFallback
                ? new SpeedResolutionCoordinator.Result(match, false, false) : resolved;
        logSpeedLimitTransition(currentLocation, displayedResolution, radarLimitFallback);
        if (whereAmI != null) whereAmI.resolve(currentLocation, match);
        if (drivingOverlay != null) {
            drivingSign.setLimit(match == null ? null : match.limitKmh, match != null && match.exact);
            drivingOverlay.road(match == null ? null : match.limitKmh,
                    match != null && match.exact, radarLimitFallback);
            drivingOverlay.mapRoad(match == null ? null : match.osmId,
                    match == null ? null : match.roadRef,
                    match == null ? null : match.roadName,
                    match == null ? Double.NaN : match.roadBearingDegrees,
                    currentLocation != null && currentLocation.hasBearing()
                            ? currentLocation.getBearing() : null);
        }
        if (match == null) {
            speedLimitView.setLimit(null);
            if (speedGauge != null) speedGauge.setRoadLimit(null);
            if (speedLimitState != null) {
                speedLimitState.setText("Sin dato fiable para este tramo");
                speedLimitState.setTextColor(MUTED);
            }
        } else {
            speedLimitView.setLimit(match.limitKmh, match.exact);
            if (speedGauge != null) speedGauge.setRoadLimit(match.exact ? match.limitKmh : null);
            if (speedLimitState != null) {
                if (match.exact) {
                    String source = radarLimitFallback ? "LÍMITE RADAR"
                            : resolved.dgt ? "LÍMITE DGT"
                            : resolved.tomTom ? "LÍMITE TOMTOM" : "LÍMITE OSM";
                    speedLimitState.setText(String.format(Locale.getDefault(), "%s · %.0f m",
                            source, match.distanceMeters));
                    speedLimitState.setTextColor(Color.rgb(245, 116, 96));
                } else {
                    speedLimitState.setText("S-7 ACONSEJADA · "
                            + SpeedLimitRepository.roadClassLabel(match.roadClass)
                            + ("unclassified".equalsIgnoreCase(match.roadClass)
                            && match.roadRef.isEmpty() ? " urbana" : ""));
                    speedLimitState.setTextColor(Color.rgb(91, 171, 246));
                }
            }
        }
        if (speedLimitUpdateInfo != null) {
            SpeedLimitRepository.UpdateStamp stamp = speedLimits.lastSuccessfulUpdateStamp();
            if (stamp == null) {
                speedLimitUpdateInfo.setText("Base local instalada\n"
                        + speedLimits.inventorySummary());
                speedLimitUpdateInfo.setTextColor(MUTED);
            } else {
                speedLimitUpdateInfo.setText("Última actualización · "
                        + SpeedLimitRepository.provinceLabel(stamp.province) + " · "
                        + shortDateTime(stamp.timestamp) + "\n"
                        + speedLimits.inventorySummary());
                speedLimitUpdateInfo.setTextColor(BLUE);
            }
        }
    }

    private boolean canKeepDisplayedSpeedLimit(Location currentLocation) {
        if (lastDisplayedSpeedLimitMatch == null || lastDisplayedSpeedLimitLocation == null
                || currentLocation == null || !currentLocation.hasAccuracy()
                || currentLocation.getAccuracy() > 10f) return false;
        double speedKmh = currentLocation.hasSpeed()
                ? Math.max(0d, currentLocation.getSpeed() * 3.6d) : 0d;
        long age = android.os.SystemClock.elapsedRealtime() - lastDisplayedSpeedLimitAt;
        if (age < 0L || age > 15_000L) return false;
        double distance = lastDisplayedSpeedLimitLocation.distanceTo(currentLocation);
        double tolerance = speedKmh >= 3d
                ? Math.max(20d, Math.min(40d, currentLocation.getAccuracy() * 5d))
                : Math.max(15d, Math.min(30d, currentLocation.getAccuracy() * 3d));
        return Double.isFinite(distance) && distance <= tolerance;
    }

    private static boolean radarRoadMatches(String radarRoad, SpeedLimitRepository.Match road) {
        if (road == null) return true;
        String radarCode = roadCodeForComparison(radarRoad);
        String roadCode = roadCodeForComparison(road.roadRef);
        if (!radarCode.isEmpty() && !roadCode.isEmpty()) return radarCode.equals(roadCode);
        String radarName = radarRoad == null ? "" : radarRoad.toLowerCase(Locale.ROOT).trim();
        String currentName = road.roadName == null ? "" : road.roadName.toLowerCase(Locale.ROOT).trim();
        return radarName.isEmpty() || currentName.isEmpty()
                || radarName.contains(currentName) || currentName.contains(radarName);
    }

    private static String roadCodeForComparison(String value) {
        if (value == null) return "";
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?:^|[^A-Z0-9])([A-Z]{1,4})\\s*-?\\s*(\\d{1,4})(?:$|[^A-Z0-9])")
                .matcher(value.toUpperCase(Locale.ROOT));
        return matcher.find() ? matcher.group(1) + "-" + matcher.group(2) : "";
    }

    /**
     * Writes one compact, auditable event whenever the effective limit/source/road changes.
     * The feature is explicitly opt-in because coordinates are personal movement data.
     */
    private void logSpeedLimitTransition(Location location, SpeedResolutionCoordinator.Result resolved,
                                         boolean radarLimitFallback) {
        if (!isSpeedLimitTransitionDebugEnabled()) return;
        SpeedLimitRepository.Match match = resolved == null ? null : resolved.match;
        String source = match == null ? "SIN_DATO"
                : radarLimitFallback ? "RADAR"
                : resolved.dgt ? "DGT"
                : resolved.tomTom ? "TOMTOM"
                : match.exact ? "OSM" : "OSM_RECOMENDADA";
        String roadRef = match == null ? "" : safeDebugValue(match.roadRef);
        String roadName = match == null ? "" : safeDebugValue(match.roadName);
        String resolutionReason = resolved == null ? "RESOLUCIÓN_NO_DISPONIBLE"
                : safeDebugValue(resolved.reason);
        String signature = match == null ? "SIN_DATO|" + resolutionReason
                : source + "|" + match.limitKmh + "|" + roadRef + "|" + roadName
                + "|" + resolutionReason;
        if (signature.equals(lastSpeedLimitTransitionSignature)) return;

        String currentLabel = match == null ? "sin límite"
                : String.format(Locale.ROOT, "%d km/h [%s]%s%s",
                match.limitKmh, source,
                roadRef.isEmpty() ? "" : " · " + roadRef,
                roadName.isEmpty() ? "" : " · " + roadName);
        StringBuilder event = new StringBuilder(420);
        event.append("CAMBIO DE LÍMITE")
                .append(" · anterior=").append(lastSpeedLimitTransitionLabel)
                .append(" · nuevo=").append(currentLabel)
                .append(" · motivo_resolución=")
                .append(resolutionReason.isEmpty() ? "sin detalle" : resolutionReason);
        if (location == null) {
            event.append(" · ubicación=sin GPS");
        } else {
            event.append(String.format(Locale.ROOT,
                    " · lat=%.6f · lon=%.6f · StreetView=https://www.google.com/maps/@?api=1&map_action=pano&viewpoint=%.6f,%.6f",
                    location.getLatitude(), location.getLongitude(),
                    location.getLatitude(), location.getLongitude()));
            event.append(" · precisión=").append(location.hasAccuracy()
                    ? String.format(Locale.ROOT, "%.1f m", location.getAccuracy())
                    : "no publicada");
            if (location.hasBearing()) {
                event.append(String.format(Locale.ROOT, " · rumbo=%.0f°", location.getBearing()));
            }
            if (location.hasSpeed()) {
                event.append(String.format(Locale.ROOT, " · velocidad=%.1f km/h",
                        Math.max(0f, location.getSpeed() * 3.6f)));
            }
        }
        if (match != null) {
            event.append(match.exact ? " · naturaleza=límite explícito"
                    : " · naturaleza=recomendación");
            event.append(String.format(Locale.ROOT, " · distancia_coincidencia=%.1f m",
                    match.distanceMeters));
            event.append(String.format(Locale.ROOT, " · distancia_vía=%.1f m", match.distanceMeters));
            if (match.updatedAt > 0L) {
                event.append(" · fecha_dato_epoch_ms=").append(match.updatedAt);
            }
            if (match.roadClass != null && !match.roadClass.trim().isEmpty()) {
                event.append(" · clase_vía=").append(safeDebugValue(match.roadClass));
            }
            if (!Double.isNaN(match.alongMeters)) {
                event.append(String.format(Locale.ROOT, " · posición_en_tramo=%.1f m",
                        match.alongMeters));
            }
            if (!roadName.isEmpty()) event.append(" · nombre_vía=").append(roadName);
            if (!roadRef.isEmpty()) event.append(" · ref_vía=").append(roadRef);
            if (match.osmId != null && !match.osmId.isEmpty()) {
                event.append(" · id=").append(safeDebugValue(match.osmId));
            }
            event.append(" · provincia=").append(safeDebugValue(match.province));
            if (!Double.isNaN(match.headingDifferenceDegrees)) {
                event.append(String.format(Locale.ROOT, " · Δrumbo_vía=%.0f°",
                        match.headingDifferenceDegrees));
            }
        }
        lastSpeedLimitTransitionSignature = signature;
        lastSpeedLimitTransitionLabel = currentLabel;
        AppSessionLog.event("LÍMITES DEBUG", event.toString());
    }

    private boolean isSpeedLimitTransitionDebugEnabled() {
        return uiPreferences != null
                && uiPreferences.getBoolean(KEY_DEBUG_SPEED_LIMIT_TRANSITIONS, false);
    }

    private static String safeDebugValue(String value) {
        return value == null ? "" : value.replace('\n', ' ').replace('\r', ' ').trim();
    }

    private void updateSpeedLimitDebugButton() {
        if (speedLimitDebugButton == null) return;
        boolean enabled = isSpeedLimitTransitionDebugEnabled();
        speedLimitDebugButton.setText(enabled
                ? "DEBUG LÍMITES + GPS · ACTIVO"
                : "ACTIVAR DEBUG · CAMBIOS DE LÍMITE + GPS");
        speedLimitDebugButton.setTextColor(enabled ? ACCENT : TEXT);
        speedLimitDebugButton.setContentDescription(enabled
                ? "Desactivar registro de cambios de límite con ubicación"
                : "Activar registro de cambios de límite con ubicación");
    }

    private void toggleSpeedLimitTransitionDebug() {
        boolean enabled = !isSpeedLimitTransitionDebugEnabled();
        uiPreferences.edit().putBoolean(KEY_DEBUG_SPEED_LIMIT_TRANSITIONS, enabled).apply();
        lastSpeedLimitTransitionSignature = "";
        lastSpeedLimitTransitionLabel = "sin dato";
        if (enabled && gps != null && !gps.isCoordinateLoggingEnabled()) {
            // This explicit debug action is the user's consent to include coordinates.
            gps.setCoordinateLoggingEnabled(true);
        }
        AppSessionLog.event("LÍMITES DEBUG", enabled
                ? "ACTIVADO · se registrará cada transición con coordenadas y enlace de Maps"
                : "DESACTIVADO · no se registrarán nuevas transiciones de límite");
        updateSpeedLimitDebugButton();
        toast(enabled
                ? "Debug de cambios de límite activado; se guardarán coordenadas"
                : "Debug de cambios de límite desactivado");
    }

    private void markSpeedLimitIncident() {
        Location location = gps == null ? null : gps.getLastLocation();
        if (location == null) {
            toast("Todavía no hay una posición GPS válida");
            return;
        }
        SpeedResolutionCoordinator.Result result = speedResolver == null
                ? null : speedResolver.resolve(location);
        SpeedLimitRepository.Match match = result == null ? null : result.match;
        String road = match == null ? "sin vía asociada"
                : (!match.roadRef.isEmpty() ? match.roadRef
                : !match.roadName.isEmpty() ? match.roadName : match.roadClass);
        String limit = match == null ? "sin límite"
                : match.limitKmh + " km/h · " + (result.dgt ? "DGT"
                : result.tomTom ? "TomTom" : match.exact ? "OSM" : "estimado");
        String coordinates = String.format(Locale.ROOT, "%.7f,%.7f",
                location.getLatitude(), location.getLongitude());
        String maps = "https://www.google.com/maps?q=" + coordinates;
        AppSessionLog.event("INCIDENCIA LÍMITE", "MARCA MANUAL · gps=" + coordinates
                + " · precisión=" + (location.hasAccuracy() ? location.getAccuracy() + " m" : "sin dato")
                + " · vía=" + safeDebugValue(road)
                + " · mostrado=" + limit
                + (match != null && match.osmId != null ? " · osm=" + match.osmId : "")
                + " · " + maps);
        toast("Incidencia marcada en el log con posición, vía y límite");
    }

    private void openCurrentPositionInMaps() {
        Location location = gps == null ? null : gps.getLastLocation();
        if (location == null || !Double.isFinite(location.getLatitude())
                || !Double.isFinite(location.getLongitude())) {
            toast("Todavía no hay una posición GPS válida");
            return;
        }
        String coordinates = String.format(Locale.ROOT, "%.6f,%.6f",
                location.getLatitude(), location.getLongitude());
        Intent geo = new Intent(Intent.ACTION_VIEW,
                Uri.parse("geo:" + coordinates + "?q=" + Uri.encode(coordinates)));
        try {
            startActivity(geo);
        } catch (Exception unavailable) {
            Intent web = new Intent(Intent.ACTION_VIEW, Uri.parse(
                    "https://www.google.com/maps/search/?api=1&query="
                            + Uri.encode(coordinates)));
            try {
                startActivity(web);
            } catch (Exception ignored) {
                toast("No hay una aplicación de mapas disponible");
            }
        }
    }

    private void refreshRadarWidget() {
        if (radarNoticeView == null || inviveNoticeView == null || radars == null
                || invive == null || gps == null) return;
        DrivingContext.Snapshot context = drivingContext.snapshot();
        Location currentLocation = context.location != null ? context.location : gps.getLastLocation();
        VehicleValue<?> speed = vehicleData == null ? null : vehicleData.get(VehicleField.SPEED);
        Double speedValue = context.speedKmh != null ? context.speedKmh
                : speed != null && speed.isAvailable() && speed.value() instanceof Number
                ? ((Number) speed.value()).doubleValue() : null;
        RadarRepository.Alert alert = radars.alert(currentLocation, speedValue);
        RadarRepository.Alert previousRadarAlert = activeRadarAlert;
        activeRadarAlert = alert;
        boolean previousRadarLimitActive = previousRadarAlert != null
                && previousRadarAlert.trajectoryConfirmed
                && previousRadarAlert.cameraLimitKmh != null
                && previousRadarAlert.distanceMeters <= 300d;
        boolean currentRadarLimitActive = alert != null && alert.trajectoryConfirmed
                && alert.cameraLimitKmh != null && alert.distanceMeters <= 300d;
        boolean radarDisplayChanged = previousRadarLimitActive != currentRadarLimitActive
                || previousRadarAlert == null != (alert == null)
                || previousRadarAlert != null && alert != null
                && (!previousRadarAlert.id.equals(alert.id)
                || !java.util.Objects.equals(previousRadarAlert.cameraLimitKmh, alert.cameraLimitKmh));
        SpeedResolutionCoordinator.Result resolved = speedResolver.resolve(currentLocation);
        SpeedLimitRepository.Match limit = resolved.match;
        TrafficIncidentRepository.Alert trafficAlert = alert==null
                ?trafficIncidents.alert(currentLocation,limit==null?"":limit.roadRef,
                limit==null?"":limit.roadName):null;
        InviveRepository.Alert surveillance = alert == null && trafficAlert == null
                ? invive.alert(currentLocation, limit, speedValue) : null;
        drivingContext.alerts(alert, surveillance);
        if (radarDisplayChanged) refreshSpeedLimitWidget();
        if (drivingOverlay != null) drivingOverlay.radarLimit(alert == null ? null : alert.cameraLimitKmh);
        if (drivingOverlay != null) drivingOverlay.mapRadarAlert(alert == null ? null : alert.id);
        if (alert == null) {
            radarNoticeView.setVisibility(View.GONE);
            if (drivingRadar != null) drivingRadar.setVisibility(View.GONE);
            if (radarSpeech != null) radarSpeech.onAlertCleared();
            if(trafficAlert!=null){
                inviveNoticeView.setVisibility(View.GONE);
                if(drivingInvive!=null)drivingInvive.setVisibility(View.GONE);
                if(drivingIncident!=null){drivingIncident.setAlert(trafficAlert);drivingIncident.setVisibility(View.VISIBLE);}
                if(drivingOverlay!=null)drivingOverlay.alertPriority(true);
                updateVehicleNoticeLayout(true);
                return;
            }
            if(drivingIncident!=null)drivingIncident.setVisibility(View.GONE);
            if (surveillance == null) {
                inviveNoticeView.setVisibility(View.GONE);
                if (drivingInvive != null) drivingInvive.setVisibility(View.GONE);
                updateVehicleNoticeLayout(false);
                if (drivingOverlay != null) drivingOverlay.alertPriority(false);
            } else {
                inviveNoticeView.setAlert(surveillance);
                inviveNoticeView.setVisibility(View.VISIBLE);
                if (drivingInvive != null) {
                    drivingInvive.setAlert(surveillance);
                    drivingInvive.setVisibility(View.VISIBLE);
                }
                updateVehicleNoticeLayout(true);
                if (drivingOverlay != null) drivingOverlay.alertPriority(true);
            }
            return;
        }
        inviveNoticeView.setVisibility(View.GONE);
        if (drivingInvive != null) drivingInvive.setVisibility(View.GONE);
        if(drivingIncident!=null)drivingIncident.setVisibility(View.GONE);
        Integer cameraLimit = alert.cameraLimitKmh != null ? alert.cameraLimitKmh
                : limit != null && limit.exact ? limit.limitKmh : null;
        radarNoticeView.setAlert(alert, cameraLimit);
        if (drivingRadar != null) {
            drivingRadar.setAlert(alert, cameraLimit);
            drivingRadar.setVisibility(View.VISIBLE);
        }
        radarNoticeView.setVisibility(View.VISIBLE);
        updateVehicleNoticeLayout(true);
        if (drivingOverlay != null) drivingOverlay.alertPriority(true);
        // Both the official inventory and the fixed-only local complementary seed may warn.
        // RadarSpeechAnnouncer itself rejects non-fixed records, so sections and any excluded
        // categories never acquire a spoken warning.
        if (radarSpeech != null) radarSpeech.onAlert(alert, limit);
    }

    /**
     * The upper dashboard row has a fixed height on the radio. When a local radar or INVIVE
     * notice is visible, reserve space for it by slightly compacting only the gauge row. This
     * keeps the full-width notice and its distance readable instead of clipping it below the card.
     */
    private void updateVehicleNoticeLayout(boolean noticeVisible) {
        if (drivingViewActive) return;
        if (vehicleNoticeContent == null) return;
        android.view.ViewGroup.LayoutParams raw = vehicleNoticeContent.getLayoutParams();
        if (!(raw instanceof LinearLayout.LayoutParams)) return;
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) raw;
        int target = dp(noticeVisible ? 164 : 190);
        if(speedLimitView != null) {
            android.view.ViewGroup.LayoutParams signParams=speedLimitView.getLayoutParams();
            int side=dp(noticeVisible?105:130);
            if(signParams.height!=side) {
                signParams.height=side; signParams.width=side;
                speedLimitView.setLayoutParams(signParams);
            }
        }
        if (params.height == target) return;
        params.height = target;
        vehicleNoticeContent.setLayoutParams(params);
    }

    private void setDrivingView(boolean enabled) {
        if (drivingOverlay == null || vehicleNoticeContent == null || gaugeHome == null
                || drivingViewActive == enabled) return;
        drivingViewActive = enabled;
        if (modeShortcut != null) {
            modeShortcut.setText(enabled ? "⌂" : "▶");
            modeShortcut.setContentDescription(enabled
                    ? "Volver a pantalla de reposo" : "Abrir modo conducción");
        }
        refreshAutomaticUpdateProgress();
        drivingOverlay.animate().cancel();
        root.animate().cancel();
        if (enabled) {
            refreshVehicle();
            // Entering the enlarged dashboard can race the next asynchronous map lookup. Keep
            // the last nearby result on the enlarged sign during that transition; a subsequent
            // precise fix replaces it, while the short expiry prevents an old road from living
            // indefinitely when the phone GPS disconnects.
            reapplyLastDisplayedSpeedLimitToDrivingView();
            drivingOverlay.setVisibility(View.VISIBLE);
            drivingOverlay.setAlpha(0f);
            drivingOverlay.setScaleX(1.06f);
            drivingOverlay.setScaleY(1.06f);
            drivingOverlay.setTranslationY(dp(18));
            drivingOverlay.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(720)
                    .setInterpolator(new android.view.animation.PathInterpolator(.16f,1f,.3f,1f)).start();
            drivingOverlay.animateInstruments(true);
            root.animate().alpha(0f).scaleX(.94f).scaleY(.94f).translationY(-dp(12)).setDuration(500)
                    .setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator()).start();
        } else {
            drivingOverlay.animateInstruments(false);
            root.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(620)
                    .setInterpolator(new android.view.animation.PathInterpolator(.16f,1f,.3f,1f)).start();
            drivingOverlay.animate().alpha(0f).scaleX(1.035f).scaleY(1.035f).translationY(dp(10)).setDuration(450)
                    .withEndAction(() -> { if (!drivingViewActive) drivingOverlay.setVisibility(View.GONE); }).start();
        }
        AppSessionLog.event("UI CONDUCCIÓN", enabled ? "Vista ampliada · movimiento GPS confirmado"
                : "Vista habitual · 30 segundos detenido con GPS válido");
    }

    private void reapplyLastDisplayedSpeedLimitToDrivingView() {
        if (drivingOverlay == null || lastDisplayedSpeedLimitMatch == null) return;
        long age = android.os.SystemClock.elapsedRealtime() - lastDisplayedSpeedLimitAt;
        if (age < 0L || age > 30_000L) return;
        SpeedLimitRepository.Match match = lastDisplayedSpeedLimitMatch;
        if (drivingSign != null) drivingSign.setLimit(match.limitKmh, match.exact);
        drivingOverlay.road(match.limitKmh, match.exact, false);
    }

    private void chooseSpeedLimitProvince() {
        if (speedLimits == null) return;
        if (!speedLimits.isInternetAvailable()) {
            toast("La radio no tiene una conexión a Internet disponible");
            return;
        }
        String[] labels = SpeedLimitRepository.supportedProvinceLabels();
        String[] codes = SpeedLimitRepository.supportedProvinceCodes();
        LinearLayout box = vertical();
        box.setBackgroundColor(PANEL);
        box.setPadding(dp(12), dp(6), dp(12), dp(4));
        TextView description = txt("Actualiza solo una zona. La opción GPS consulta 5 km;\n"
                + "Alicante, Murcia, Valencia y Albacete actualizan su provincia completa.",
                12, TEXT, false);
        description.setPadding(dp(8), dp(2), dp(8), dp(10));
        box.addView(description, lp(-1, dp(48)));
        RadioGroup choices = new RadioGroup(this);
        choices.setOrientation(LinearLayout.VERTICAL);
        RadioButton firstChoice = null;
        for (int i = 0; i < labels.length; i++) {
            RadioButton choice = new RadioButton(this);
            choice.setId(1000 + i);
            if (firstChoice == null) firstChoice = choice;
            choice.setText(labels[i]);
            choice.setTextColor(TEXT);
            choice.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            choice.setGravity(Gravity.CENTER_VERTICAL);
            choice.setPadding(dp(4), 0, dp(4), 0);
            choices.addView(choice, new RadioGroup.LayoutParams(-1, dp(48)));
        }
        if (firstChoice != null) choices.check(firstChoice.getId());
        box.addView(choices, lp(-1, dp(48 * labels.length)));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Actualizar límites locales")
                .setView(box)
                .setNegativeButton("CANCELAR", null)
                .create();
        choices.setOnCheckedChangeListener((group, checkedId) -> {
            int which = checkedId - 1000;
            if (which < 0 || which >= codes.length) return;
            dialog.dismiss();
            updateSpeedLimitsFromInternet(codes[which]);
        });
        showSized(dialog, .60f, .72f);
    }

    private void updateSpeedLimitsFromWifi() {
        chooseSpeedLimitProvince();
    }

    private void updateSpeedLimitsFromInternet(String province) {
        if (speedLimits == null) return;
        if (!speedLimits.isInternetAvailable()) {
            toast("La radio no tiene una conexión a Internet disponible");
            return;
        }
        if (!beginBackgroundUpdate("Límites OSM e INVIVE · " + province)) return;
        if (speedLimitRefresh != null) {
            speedLimitRefresh.setEnabled(false);
            speedLimitRefresh.setText("ACTUALIZANDO…");
        }
        UpdatesProgressDialog progress = new UpdatesProgressDialog(
                new String[]{"Límites locales", "Zonas de vigilancia"});
        progress.show();
        updateCoordinator.speedAndSurveillance(gps.getLastLocation(), province,
                updateListener(progress));
    }

    private void refreshBoardSummaryRows() {
        if (boardSummaryRows == null) return;
        boardSummaryRows.removeAllViews();
        VehicleField[] fields = {VehicleField.RANGE, VehicleField.CONSUMPTION,
                VehicleField.EXTERIOR_TEMPERATURE, VehicleField.ODOMETER};
        int shown = 0;
        for (VehicleField field : fields) {
            if (!vehiclePreferences.getBoolean("show_" + field.key(), true)) continue;
            String value = boardSummaryValue(field);
            if (value == null) continue;
            if (shown > 0) boardSummaryRows.addView(horizontalDivider(), lp(-1, dp(1)));
            boardSummaryRows.addView(summaryRow(field, value), lp(-1, 0, 1));
            shown++;
        }
        if (shown == 0) {
            TextView empty = txt("Esperando datos reales", 11, MUTED, false);
            empty.setGravity(Gravity.CENTER);
            boardSummaryRows.addView(empty, lp(-1, 0, 1));
        }
    }

    private View summaryRow(VehicleField field, String value) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(2), 0, dp(2));
        ImageView icon = new ImageView(this);
        icon.setImageResource(vehicleIcon(field));
        row.addView(icon, lp(dp(27), dp(27)));
        TextView label = txt(boardSummaryLabel(field), 10, TEXT, false);
        label.setSingleLine(true);
        label.setPadding(dp(6), 0, 0, 0);
        row.addView(label, lp(0, -1, 1));
        // The unit remains beside the number so the vehicle value is readable at a glance.
        // Consumption can be two digits before the decimal; the former 120 dp column clipped
        // the leading digit on the physical radio although the CAN value was correct.
        int readingSize = field == VehicleField.CONSUMPTION || field == VehicleField.ODOMETER
                ? 20 : 22;
        TextView reading = txt(value, readingSize, TEXT, true);
        reading.setSingleLine(true);
        reading.setIncludeFontPadding(false);
        reading.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        int valueColor = boardSummaryValueColor(field, value);
        reading.setTextColor(valueColor);
        reading.setShadowLayer(valueColor == TEXT ? 0f : dp(2), 0f, 0f, Color.WHITE);
        // Let the reading consume only the width it actually needs. A fixed wide column made
        // the short labels (Autonomía, Consumo, Exterior) truncate on the 1280x720 radio.
        row.addView(reading, lp(-2, -1));
        return row;
    }

    private int boardSummaryValueColor(VehicleField field, String value) {
        if (field != VehicleField.RANGE) return TEXT;
        Double rangeKm = leadingNumber(value);
        if (rangeKm == null) return TEXT;
        if (rangeKm <= 100d) return Color.rgb(225, 38, 38);
        if (rangeKm < 200d) return Color.rgb(246, 126, 13);
        return TEXT;
    }

    private static Double leadingNumber(String value) {
        if (value == null) return null;
        String normalized = value.trim().replace(',', '.').replaceAll("[^0-9.+-]", " ").trim();
        if (normalized.isEmpty()) return null;
        String[] tokens = normalized.split("\\s+");
        try {
            return Double.parseDouble(tokens[0]);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /** Keep labels short and place units after the large reading for distance legibility. */
    private String boardSummaryLabel(VehicleField field) {
        if (field == VehicleField.RANGE) return "Autonomía";
        if (field == VehicleField.CONSUMPTION) return "Consumo";
        if (field == VehicleField.EXTERIOR_TEMPERATURE) return "Exterior";
        if (field == VehicleField.ODOMETER) return "Kilómetros totales";
        return vehiclePanelLabel(field);
    }

    private String boardSummaryValue(VehicleField field) {
        // Documentation captures can inject a clearly debug-only presentation scenario through
        // src/debug. Release builds always take this branch as false and therefore remain tied to
        // confirmed, passive vehicle sources only.
        boolean debuggable = (getApplicationInfo().flags
                & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        if (debuggable && uiPreferences.getBoolean("debug_presentation_active", false)) {
            if (field == VehicleField.RANGE) return "700 km";
            if (field == VehicleField.CONSUMPTION) return "6,2 l/100km";
            if (field == VehicleField.EXTERIOR_TEMPERATURE) return "28,0 °C";
        }
        VehicleValue<?> value = vehicleData.get(field);
        if (!value.isAvailable() || !(value.value() instanceof Double)) return null;
        double number = (Double) value.value();
        if (field == VehicleField.RANGE) return String.format(Locale.getDefault(), "%.0f km", number);
        if (field == VehicleField.ODOMETER) return String.format(Locale.getDefault(), "%,.0f km", number);
        if (field == VehicleField.CONSUMPTION) return String.format(Locale.getDefault(), "%.1f l/100km", number);
        if (field == VehicleField.EXTERIOR_TEMPERATURE) return String.format(Locale.getDefault(), "%.1f °C", number);
        return String.format(Locale.getDefault(), "%.0f", number);
    }

    private String shortSource(VehicleSource source) {
        if (source == null) return "desconocida";
        if (source == VehicleSource.GPS) return "GPS";
        if (source == VehicleSource.OEM_CAN_SERVICE) return "CAN";
        if (source == VehicleSource.JCRK01_CYA) return "JCRK01";
        if (source == VehicleSource.ANDROID_AUTOMOTIVE) return "Android Automotive";
        return source.name();
    }

    private void refreshStatus() {
        if (statusBar == null) return;
        statusBar.removeAllViews();

        LinearLayout heading = horizontal();
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setPadding(dp(4), 0, dp(15), 0);
        heading.setBackground(statusHeadingBg());
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(statusBadgeBg());
        ImageView vehicleIcon = new ImageView(this);
        vehicleIcon.setImageResource(R.drawable.bmw_e87_front_status_v1);
        vehicleIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        vehicleIcon.setContentDescription("Estado del vehículo");
        FrameLayout.LayoutParams iconParams = frameLp(dp(46), dp(46), Gravity.CENTER);
        badge.addView(vehicleIcon, iconParams);
        heading.addView(badge, lp(dp(50), dp(50)));
        TextView headingText = txt("ESTADO DEL VEHÍCULO", 15, Color.rgb(124, 180, 239), false);
        headingText.setGravity(Gravity.CENTER_VERTICAL);
        headingText.setPadding(dp(10), 0, 0, 0);
        heading.addView(headingText, lp(0, -1, 1));
        heading.setOnClickListener(v -> diagnosticModal());
        statusBar.addView(heading, lp(dp(256), -1));

        VehicleField[] fields = {VehicleField.LIGHTS, VehicleField.REVERSE,
                VehicleField.PARKING_BRAKE, VehicleField.SEATBELT, VehicleField.DOORS};
        java.util.List<VehicleField> active = new java.util.ArrayList<>();
        for (VehicleField field : fields) {
            String value = vehicleValue(field);
            // Show lights both on and off when the radio has a trustworthy reading.
            // Other status tiles remain limited to actionable states.
            if (field == VehicleField.LIGHTS ? value != null
                    : VehicleStatusPolicy.isActive(field, value)) active.add(field);
        }
        if (!active.isEmpty()) statusBar.addView(statusDivider(), lp(dp(1), dp(34)));
        for (int i = 0; i < active.size(); i++) {
            VehicleField field = active.get(i);
            LinearLayout.LayoutParams params = lp(0, -1, 1);
            statusBar.addView(statusTile(field), params);
            if (i < active.size() - 1) statusBar.addView(statusDivider(), lp(dp(1), dp(34)));
        }
        if (active.isEmpty()) statusBar.addView(new View(this), lp(0, -1, 1));
        if (automaticUpdatePanel != null) {
            statusBar.addView(automaticUpdatePanel, lp(dp(460), -1));
        }
        statusBar.addView(statusDivider(), lp(dp(1), dp(34)));
        statusBar.addView(statusMaintenanceButton(), lp(dp(58), -1));
        statusBar.addView(statusDivider(), lp(dp(1), dp(34)));
        statusBar.addView(statusToolButton(), lp(dp(58), -1));
        refreshAutomaticUpdateProgress();
    }

    private String vehicleValue(VehicleField field) {
        VehicleValue<?> value = vehicleData.get(field);
        if (!value.isAvailable() || value.value() == null) return null;
        if (value.value() instanceof Double) {
            double number = (Double) value.value();
            if (field == VehicleField.SPEED) return String.format(Locale.getDefault(), "%.0f km/h", number);
            if (field == VehicleField.RANGE) return String.format(Locale.getDefault(), "%.0f km", number);
            if (field == VehicleField.ODOMETER) return String.format(Locale.getDefault(), "%,.0f km", number);
            if (field == VehicleField.CONSUMPTION) return String.format(Locale.getDefault(), "%.1f l/100km", number);
            if (field == VehicleField.RPM) return String.format(Locale.getDefault(), "%.0f rpm", number);
            if (field == VehicleField.EXTERIOR_TEMPERATURE) {
                return String.format(Locale.getDefault(), "%.1f °C", number);
            }
            return String.format(Locale.getDefault(), "%.0f °C", number);
        }
        if (value.value() instanceof Boolean) return (Boolean) value.value() ? "Activo" : "Inactivo";
        if (value.value() instanceof CharSequence) return value.value().toString();
        // No arbitrary diagnostic extra is promoted to vehicle data.
        return null;
    }

    private View vehicleRow(VehicleField field, String value) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), 0, dp(5), 0);
        ImageView icon = new ImageView(this);
        icon.setImageResource(vehicleIcon(field));
        row.addView(icon, lp(dp(26), dp(26)));
        TextView label = txt(vehiclePanelLabel(field), 13, value == null ? MUTED : TEXT, false);
        label.setPadding(dp(8), 0, 0, 0);
        row.addView(label, lp(0, -1, 1));
        int readingColor = value == null ? MUTED : TEXT;
        if (field == VehicleField.SPEED && value != null) {
            VehicleValue<?> speed = vehicleData.get(VehicleField.SPEED);
            if (speed.isAvailable() && speed.value() instanceof Double) {
                readingColor = ((Double) speed.value()) > 120d
                        ? Color.rgb(246, 126, 13) : Color.rgb(72, 196, 118);
            }
        }
        TextView reading = txt(value == null ? "—" : value, 13, readingColor, false);
        reading.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        row.addView(reading, lp(dp(92), -1));
        return row;
    }

    private int vehicleIcon(VehicleField field) {
        if (field == VehicleField.SPEED) return R.drawable.ic_vehicle_speed;
        if (field == VehicleField.GEAR) return R.drawable.ic_vehicle_speed;
        if (field == VehicleField.RPM) return R.drawable.ic_vehicle_consumption;
        if (field == VehicleField.RANGE) return R.drawable.ic_vehicle_range;
        if (field == VehicleField.ODOMETER) return R.drawable.ic_vehicle_range;
        if (field == VehicleField.CONSUMPTION) return R.drawable.ic_vehicle_consumption;
        return R.drawable.ic_vehicle_temperature;
    }

    private String vehiclePanelLabel(VehicleField field) {
        if (field == VehicleField.GEAR) return "Caja";
        if (field == VehicleField.RPM) return "Revoluciones";
        if (field == VehicleField.CONSUMPTION) return "Consumo";
        if (field == VehicleField.CLIMATE_TEMPERATURE) return "Temperatura";
        return field.label();
    }

    private View statusTile(VehicleField field) {
        String value = vehicleValue(field);
        int tone = statusTone(field, value);
        LinearLayout item = horizontal();
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(dp(8), dp(2), dp(5), dp(2));
        StatusIconView icon = new StatusIconView(this, statusIconKind(field), tone);
        icon.setContentDescription(statusLabel(field) + ": " + (value == null ? "sin fuente" : value));
        item.addView(icon, lp(dp(31), dp(31)));
        TextView state = txt(statusSentence(field, value), 10, value == null ? MUTED : TEXT, false);
        state.setGravity(Gravity.CENTER_VERTICAL);
        state.setMaxLines(1);
        state.setPadding(dp(7), 0, 0, 0);
        item.addView(state, lp(0, -1, 1));
        item.setOnClickListener(v -> diagnosticModal());
        return item;
    }

    private View statusToolButton() {
        FrameLayout button = new FrameLayout(this);
        button.setForegroundGravity(Gravity.CENTER);
        button.setBackground(slotBg());
        button.setContentDescription("Ajustes de iDrive");
        ImageView settings = new ImageView(this);
        settings.setImageResource(R.drawable.ic_menu_settings);
        settings.setColorFilter(BLUE);
        settings.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        settings.setContentDescription("Configuración");
        button.addView(settings, frameLp(dp(34), dp(34), Gravity.CENTER));
        button.setOnClickListener(v -> settingsModal());
        return button;
    }

    /** Three stable entry points keep the original debug/permission flow separate from updates. */
    private void individualUpdatesModal() {
        LinearLayout box = vertical();
        box.setBackgroundColor(PANEL);
        box.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView note = txt("Utiliza estas acciones sólo para repetir una fuente concreta. "
                + "La actualización completa sigue siendo la opción recomendada.",
                11, TEXT, false);
        note.setPadding(dp(8), dp(2), dp(8), dp(10));
        box.addView(note, lp(-1, dp(54)));

        LinearLayout firstRow = horizontal();
        LinearLayout secondRow = horizontal();
        Button osm = dialogButton("OSM · ALICANTE");
        Button fuel = dialogButton("GASOLINERAS");
        Button radar = dialogButton("RADARES DGT");
        Button dgt = dialogButton("LÍMITES DGT");
        Button inviveButton = dialogButton("INVIVE");
        firstRow.addView(osm, lp(0, dp(52), 1));
        firstRow.addView(fuel, lp(0, dp(52), 1));
        secondRow.addView(radar, lp(0, dp(52), 1));
        secondRow.addView(dgt, lp(0, dp(52), 1));
        secondRow.addView(inviveButton, lp(0, dp(52), 1));
        box.addView(firstRow, lp(-1, dp(52)));
        box.addView(secondRow, lp(-1, dp(52)));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Descargas individuales")
                .setView(box)
                .setNegativeButton("CERRAR", null)
                .create();
        osm.setOnClickListener(v -> { dialog.dismiss(); updateSingleOsm(); });
        fuel.setOnClickListener(v -> { dialog.dismiss(); updateSingleFuel(); });
        radar.setOnClickListener(v -> { dialog.dismiss(); updateSingleRadars(); });
        dgt.setOnClickListener(v -> { dialog.dismiss(); updateSingleDgt(); });
        inviveButton.setOnClickListener(v -> { dialog.dismiss(); updateSingleInvive(); });
        showSized(dialog, .72f, .46f);
    }

    private void tomTomTrafficModal() {
        LinearLayout box = vertical();
        box.setPadding(dp(18), dp(10), dp(18), dp(8));
        TextView explanation = txt("Complementa DGT/OSM con tráfico por tramos, incidencias, "
                + "verificación prudente de límites y direcciones TomTom. "
                + "Al activarlo, la radio enviará periódicamente un área aproximada y varias "
                + "posiciones GPS recientes a TomTom. "
                + "La clave se guarda solo en las preferencias privadas de esta instalación; no se "
                + "incluye en el APK, en GitHub ni en los logs. La app limita las consultas para "
                + "proteger la cuota gratuita.", 12, TEXT, false);
        explanation.setPadding(0, 0, 0, dp(10));
        box.addView(explanation, lp(-1, -2));
        EditText key = new EditText(this);
        key.setHint("Clave API de MyTomTom");
        key.setTextColor(TEXT);
        key.setHintTextColor(MUTED);
        key.setSingleLine(true);
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setText(trafficIncidents.tomTomKeyForEditing());
        key.setSelection(key.length());
        box.addView(key, lp(-1, dp(52)));
        CheckBox showKey = new CheckBox(this);
        showKey.setText("MOSTRAR CLAVE TOMTOM");
        showKey.setTextColor(TEXT);
        showKey.setOnCheckedChangeListener((button, visible) -> {
            key.setInputType(InputType.TYPE_CLASS_TEXT | (visible
                    ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            key.setSelection(key.length());
        });
        box.addView(showKey, lp(-1, dp(40)));
        CheckBox enabled = new CheckBox(this);
        enabled.setText("ACTIVAR DATOS CONECTADOS TOMTOM");
        enabled.setTextColor(TEXT);
        enabled.setChecked(trafficIncidents.tomTomEnabled());
        box.addView(enabled, lp(-1, dp(44)));
        TextView status = txt(trafficIncidents.tomTomStatus()
                + (tomTomRoadData == null ? "" : "\n" + tomTomRoadData.quotaSummary())
                + (trafficIncidents.tomTomConfigured()
                ? "\nDeja la clave vacía para conservar la actual."
                : "\nLa clave puede copiarse desde my.tomtom.com/keys."), 11, MUTED, false);
        box.addView(status, lp(-1, dp(55)));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("TomTom conectado · opcional")
                .setView(box)
                .setNegativeButton("CANCELAR", null)
                .setNeutralButton("BORRAR CLAVE", (d, w) -> {
                    trafficIncidents.configureTomTom("", false);
                    if (tomTomRoadData != null) tomTomRoadData.onConfigurationChanged();
                    toast("Clave TomTom eliminada de la radio");
                })
                .setPositiveButton("GUARDAR", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String entered = key.getText().toString().trim();
                    if (entered.isEmpty() && !trafficIncidents.tomTomConfigured()) {
                        key.setError("Introduce la clave API");
                        return;
                    }
                    if (!entered.isEmpty() && entered.length() < 16) {
                        key.setError("La clave parece incompleta");
                        return;
                    }
                    if (entered.isEmpty()) entered = getSharedPreferences(
                            "tomtom_traffic", MODE_PRIVATE).getString("api_key", "");
                    trafficIncidents.configureTomTom(entered, enabled.isChecked());
                    if (tomTomRoadData != null) tomTomRoadData.onConfigurationChanged();
                    toast(enabled.isChecked() ? "Datos conectados TomTom activados"
                            : "Clave guardada; TomTom desactivado");
                    dialog.dismiss();
                }));
        showSized(dialog, .64f, .64f);
    }

    private String lastRadarUpdateText() {
        RadarRepository.UpdateStamp stamp = radars == null ? null : radars.lastSuccessfulUpdateStamp();
        return stamp == null ? "base local instalada" : "correcta el "
                + new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(new Date(stamp.timestamp))
                + " · " + RadarRepository.label(stamp.province);
    }

    private String lastInviveUpdateText() {
        long timestamp = invive == null ? 0L : invive.lastSuccessfulUpdate("TODAS");
        return timestamp <= 0L ? "base local instalada" : "correcta el "
                + new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(new Date(timestamp))
                + " · España";
    }

    private void chooseRadarProvince() {
        if (radars == null) return;
        if (!radars.isInternetAvailable()) {
            toast("La radio no tiene una conexión a Internet disponible");
            return;
        }
        String[] labels = RadarRepository.supportedProvinceLabels();
        String[] codes = RadarRepository.supportedProvinceCodes();
        new AlertDialog.Builder(this).setTitle("Actualizar radares DGT")
                .setItems(labels, (dialog, which) -> updateRadarsFromInternet(codes[which]))
                .setNegativeButton("CANCELAR", null).show();
    }

    private void updateRadarsFromInternet(String province) {
        if (radars == null) return;
        if (!beginBackgroundUpdate("Radares DGT · " + province)) return;
        radars.refreshFromInternet(province, result -> {
            refreshRadarWidget();
            completeBackgroundUpdate();
            toast(result.message);
        });
    }

    private void updateAllSources() {
        AutomaticUpdateStateStore.pending(this, AutomaticUpdateStateStore.FUEL,
                "Actualización manual solicitada");
        AutomaticUpdateStateStore.pending(this, AutomaticUpdateStateStore.GIT,
                "Preparando lote completo…");
        if (AutomaticOnlineUpdateScheduler.forceNow(this)) {
            refreshAutomaticUpdateProgress();
            toast("Actualización completa programada; continuará en segundo plano");
            AppSessionLog.event("AUTO ACTUALIZACIÓN", "Lote completo solicitado por el usuario");
        } else {
            AutomaticUpdateStateStore.pending(this, AutomaticUpdateStateStore.FUEL,
                    "Pendiente; se reintentará con Internet");
            AutomaticUpdateStateStore.pending(this, AutomaticUpdateStateStore.GIT,
                    "Pendiente; se reintentará con Internet");
            refreshAutomaticUpdateProgress();
            toast("No se pudo iniciar ahora; se reintentará automáticamente");
        }
    }

    private void updateSingleOsm() {
        if (!beginBackgroundUpdate("OSM · Alicante")) return;
        UpdatesProgressDialog progress = new UpdatesProgressDialog(new String[]{"OSM · Alicante"});
        progress.show();
        updateCoordinator.osm(gps == null ? null : gps.getLastLocation(), updateListener(progress));
    }

    private void updateSingleFuel() {
        if (!beginBackgroundUpdate("Gasolineras")) return;
        UpdatesProgressDialog progress = new UpdatesProgressDialog(new String[]{"Gasolineras"});
        progress.show();
        updateCoordinator.fuel(updateListener(progress));
    }

    private void updateSingleRadars() {
        if (!beginBackgroundUpdate("Radares DGT nacionales")) return;
        UpdatesProgressDialog progress = new UpdatesProgressDialog(new String[]{"Radares DGT nacionales"});
        progress.show();
        updateCoordinator.radars(updateListener(progress));
    }

    private void updateSingleDgt() {
        if (!beginBackgroundUpdate("Límites DGT nacionales")) return;
        UpdatesProgressDialog progress = new UpdatesProgressDialog(new String[]{"Límites DGT nacionales"});
        progress.show();
        updateCoordinator.dgt(updateListener(progress));
    }

    private void updateSingleInvive() {
        if (!beginBackgroundUpdate("Zonas INVIVE nacionales")) return;
        UpdatesProgressDialog progress = new UpdatesProgressDialog(new String[]{"INVIVE nacional"});
        progress.show();
        updateCoordinator.surveillance(updateListener(progress));
    }

    private DataUpdateCoordinator.Listener updateListener(UpdatesProgressDialog progress) {
        return new DataUpdateCoordinator.Listener() {
            @Override public void start(int index, String message) {
                progress.startStep(index, message);
            }

            @Override public void finish(int index, boolean success, String message) {
                progress.finishStep(index, success, message);
                refreshSpeedLimitWidget();
                refreshRadarWidget();
            }

            @Override public void complete(boolean success, String summary) {
                if (speedLimitRefresh != null) {
                    speedLimitRefresh.setEnabled(true);
                    speedLimitRefresh.setText("↻");
                }
                completeBackgroundUpdate();
                progress.complete(success, summary);
            }
        };
    }

    /** Lightweight, readable progress modal suitable for the 1280x720 head unit. */
    private final class UpdatesProgressDialog {
        private final String[] labels;
        private final ProgressBar[] bars;
        private final TextView[] states;
        private final AlertDialog dialog;
        private final ProgressBar overall;
        private final TextView overallLabel;
        private int completed;
        private boolean hasWarnings;

        UpdatesProgressDialog(String[] labels) {
            this.labels = labels;
            bars = new ProgressBar[labels.length];
            states = new TextView[labels.length];
            LinearLayout box = vertical();
            box.setBackgroundColor(PANEL);
            box.setPadding(dp(14), dp(10), dp(14), dp(8));
            overallLabel = txt("Preparando…", 12, TEXT, true);
            overallLabel.setPadding(dp(4), 0, dp(4), dp(6));
            box.addView(overallLabel, lp(-1, dp(30)));
            overall = new ProgressBar(MainActivity.this, null,
                    android.R.attr.progressBarStyleHorizontal);
            overall.setMax(100); overall.setProgress(0);
            box.addView(overall, lp(-1, dp(12)));
            for (int i = 0; i < labels.length; i++) addRow(box, i, labels[i]);
            TextView note = txt("La actualización no modifica CAN, MCU ni ajustes OEM.", 10, MUTED, false);
            note.setPadding(dp(4), dp(8), dp(4), 0);
            box.addView(note, lp(-1, dp(28)));
            dialog = new AlertDialog.Builder(MainActivity.this)
                    .setTitle("Actualizando datos")
                    .setView(box)
                    .setNegativeButton("SEGUNDO PLANO", (ignored, which) -> {
                        AppSessionLog.event("ACTUALIZACIÓN", "El usuario dejó la actualización en segundo plano");
                    })
                    .setPositiveButton("OK", null)
                    .create();
        }

        private void addRow(LinearLayout box, int index, String label) {
            LinearLayout row = vertical();
            row.setPadding(dp(4), dp(4), dp(4), dp(3));
            TextView title = txt(label, 11, BLUE, true);
            title.setSingleLine(true);
            row.addView(title, lp(-1, dp(22)));
            LinearLayout statusLine = horizontal();
            bars[index] = new ProgressBar(MainActivity.this, null,
                    android.R.attr.progressBarStyleHorizontal);
            bars[index].setMax(100); bars[index].setProgress(0);
            statusLine.addView(bars[index], lp(0, dp(9), 1));
            states[index] = txt("Pendiente", 10, MUTED, false);
            states[index].setSingleLine(true);
            states[index].setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            statusLine.addView(states[index], lp(dp(225), dp(22)));
            row.addView(statusLine, lp(-1, dp(23)));
            box.addView(row, lp(-1, dp(52)));
        }

        void show() {
            dialog.show();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            showSized(dialog, .78f, Math.min(.88f, .24f + labels.length * .105f));
        }

        void startStep(int index, String message) {
            if (index < 0 || index >= bars.length) return;
            UpdateProgressStore.progress(getApplicationContext(), labels[index], message);
            bars[index].setIndeterminate(true);
            states[index].setText("En curso");
            states[index].setTextColor(BLUE);
            overallLabel.setText((index + 1) + "/" + labels.length + " · " + message);
        }

        void finishStep(int index, boolean success, String message) {
            if (index < 0 || index >= bars.length) return;
            UpdateProgressStore.progress(getApplicationContext(), labels[index], message);
            bars[index].setIndeterminate(false);
            bars[index].setProgress(100);
            boolean expectedSkip = !success && isExpectedSkip(message);
            boolean accepted = success || expectedSkip;
            states[index].setText(accepted ? "OK · " + compactUpdateMessage(message) : "Aviso · "
                    + compactUpdateMessage(message));
            states[index].setTextColor(accepted ? Color.rgb(79, 205, 132) : ACCENT);
            hasWarnings |= !accepted;
            completed = Math.max(completed, index + 1);
            overall.setProgress(Math.round(completed * 100f / labels.length));
            overallLabel.setText(completed + "/" + labels.length + " completadas");
        }

        void complete(boolean success, String summary) {
            overall.setProgress(100);
            hasWarnings |= !success;
            String state = hasWarnings ? "Terminada con avisos" : "Actualización terminada · OK";
            overallLabel.setText(summary == null || summary.trim().isEmpty()
                    ? state : state + " · " + summary);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
        }

        private boolean isExpectedSkip(String message) {
            if (message == null) return false;
            String lower = message.toLowerCase(Locale.ROOT);
            return lower.contains("menos de 24 h") || lower.contains("sin cambios")
                    || lower.contains("se conserva la caché") || lower.contains("ya está vigente");
        }

        private String compactUpdateMessage(String message) {
            if (message == null || message.trim().isEmpty()) return "sin detalle";
            String compact = message.replace("Android no publica una conexión a Internet utilizable", "sin Internet")
                    .replace("correctamente hace menos de 24 h", "<24 h");
            return compact.length() <= 54 ? compact : compact.substring(0, 51) + "…";
        }
    }

    private static String safeLower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    private String lastUpdateText(long timestamp) {
        if (timestamp <= 0L) return "aún no actualizada";
        return "correcta el " + new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
                .format(new Date(timestamp));
    }

    private String shortDateTime(long timestamp) {
        return new SimpleDateFormat("dd/MM · HH:mm", Locale.getDefault()).format(new Date(timestamp));
    }

    private View statusMaintenanceButton() {
        JancarCarProvider.MaintenanceSnapshot snapshot = vehicleData.maintenanceSnapshot();
        int tone = !snapshot.known ? BLUE : snapshot.active.isEmpty()
                ? Color.rgb(79, 205, 132) : ACCENT;
        LinearLayout button = vertical();
        button.setGravity(Gravity.CENTER);
        button.setBackground(slotBg());
        button.setContentDescription(!snapshot.known ? "Avisos de mantenimiento: datos aún no disponibles"
                : snapshot.active.isEmpty() ? "Avisos de mantenimiento: sin avisos activos"
                : "Avisos de mantenimiento: " + snapshot.active.size() + " activos");
        StatusIconView icon = new StatusIconView(this, StatusIconKind.MAINTENANCE, tone);
        button.addView(icon, lp(dp(34), dp(31)));
        TextView label = txt("REV.", 8, MUTED, true);
        label.setGravity(Gravity.CENTER);
        button.addView(label, lp(-1, dp(13)));
        button.setOnClickListener(v -> maintenanceModal());
        return button;
    }

    private String statusSentence(VehicleField field, String value) {
        String label = statusLabel(field);
        if (value == null) return label + "  —";
        if (field == VehicleField.LIGHTS) return label + " " + value.toLowerCase(new Locale("es", "ES"));
        if (field == VehicleField.PARKING_BRAKE) return value.toLowerCase(Locale.ROOT).contains("activ")
                ? "Freno activado" : "Freno liberado";
        if (field == VehicleField.SEATBELT) return "Cinturón " + value.toLowerCase(new Locale("es", "ES"));
        if (field == VehicleField.DOORS) return "Puertas " + value.toLowerCase(new Locale("es", "ES"));
        if (field == VehicleField.REVERSE) return "Marcha atrás activa";
        return label + " " + value;
    }

    private View statusDivider() {
        View divider = new View(this);
        divider.setBackgroundColor(Color.rgb(40, 70, 98));
        return divider;
    }

    private StatusIconKind statusIconKind(VehicleField field) {
        if (field == VehicleField.LIGHTS) return StatusIconKind.LIGHTS;
        if (field == VehicleField.PARKING_BRAKE) return StatusIconKind.BRAKE;
        if (field == VehicleField.SEATBELT) return StatusIconKind.SEATBELT;
        if (field == VehicleField.REVERSE) return StatusIconKind.REVERSE;
        return StatusIconKind.DOORS;
    }

    private int statusTone(VehicleField field, String value) {
        if (value == null) return Color.rgb(104, 128, 151);
        String normalized = value.toLowerCase(Locale.ROOT);
        if (field == VehicleField.LIGHTS) {
            if (normalized.contains("largas")) return Color.rgb(72, 150, 255);
            if (normalized.contains("antiniebla") || normalized.contains("emergencia")) return Color.rgb(245, 166, 35);
            if (normalized.contains("cruce") || normalized.contains("diurnas")) return Color.rgb(79, 205, 132);
            return Color.rgb(126, 151, 175);
        }
        if (field == VehicleField.PARKING_BRAKE) {
            return normalized.contains("activ") ? Color.rgb(238, 72, 66) : Color.rgb(79, 205, 132);
        }
        if (field == VehicleField.SEATBELT) {
            return normalized.contains("sin") ? Color.rgb(238, 72, 66) : Color.rgb(79, 205, 132);
        }
        if (field == VehicleField.DOORS) {
            return normalized.contains("cerrad") ? Color.rgb(79, 205, 132) : Color.rgb(245, 166, 35);
        }
        if (field == VehicleField.REVERSE) return Color.rgb(79, 205, 132);
        return BLUE;
    }

    private View horizontalDivider() {
        View divider = new View(this);
        divider.setBackgroundColor(Color.rgb(20, 45, 66));
        return divider;
    }

    private String statusLabel(VehicleField field) {
        if (field == VehicleField.PARKING_BRAKE) return "Freno de mano";
        if (field == VehicleField.SEATBELT) return "Cinturón";
        return field.label();
    }

    private boolean defaultVisible(VehicleField field) { return field.confirmedByUnit(); }

    private void vehicleModal() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout box = vertical();
        box.setPadding(dp(18), dp(8), dp(18), dp(8));
        scroll.addView(box);
        for (VehicleField field : VehicleField.values()) {
            Switch toggle = new Switch(this);
            toggle.setText(field.label() + (field.confirmedByUnit() ? "" : "  · pendiente de confirmar"));
            toggle.setTextColor(TEXT);
            toggle.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(15));
            toggle.setChecked(vehiclePreferences.getBoolean("show_" + field.key(), defaultVisible(field)));
            toggle.setOnCheckedChangeListener((button, checked) -> vehiclePreferences.edit()
                    .putBoolean("show_" + field.key(), checked).apply());
            box.addView(toggle);
        }
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Datos del vehículo")
                .setMessage("El panel es dinámico: solo aparecen campos habilitados que tengan un valor real. "
                        + "La marcha, cuando la unidad la publique, se muestra dentro del velocímetro.")
                .setView(scroll).setPositiveButton("GUARDAR", (d, w) -> refreshAll())
                .setNeutralButton("DIAGNÓSTICO", (d, w) -> diagnosticModal())
                .setNegativeButton("CANCELAR", null).create();
        showSized(dialog, .78f, .84f);
    }

    private void maintenanceModal() {
        JancarCarProvider.MaintenanceSnapshot snapshot = vehicleData.maintenanceSnapshot();
        LinearLayout box = vertical();
        box.setPadding(dp(18), dp(12), dp(18), dp(8));
        TextView summary = txt(!snapshot.known ? "Lectura OEM aún no disponible"
                : snapshot.active.isEmpty() ? "Sin avisos activos publicados por la unidad"
                : snapshot.active.size() + " aviso(s) activo(s) publicado(s) por la unidad",
                15, !snapshot.known ? BLUE : snapshot.active.isEmpty()
                        ? Color.rgb(79, 205, 132) : ACCENT, true);
        summary.setPadding(0, 0, 0, dp(10));
        box.addView(summary);
        TextView explanation = txt("Solo se muestran señales y códigos que el servicio OEM expone en lectura. "
                + "No se inventan diagnósticos ni se borra ningún aviso.", 11, MUTED, false);
        explanation.setPadding(0, 0, 0, dp(12));
        box.addView(explanation);
        if (!snapshot.known) {
            box.addView(txt(snapshot.message, 13, MUTED, false));
        } else if (snapshot.active.isEmpty()) {
            box.addView(txt("✓ No hay códigos activos en los informes OEM disponibles en esta lectura.",
                    14, Color.rgb(79, 205, 132), false));
        } else {
            for (JancarCarProvider.MaintenanceAlert alert : snapshot.active) {
                int tone = alert.severity == JancarCarProvider.MaintenanceAlert.Severity.WARNING
                        ? ACCENT : BLUE;
                TextView row = txt("• " + alert.category + " · " + alert.text, 14, tone, false);
                row.setPadding(dp(4), dp(8), dp(4), dp(8));
                row.setBackground(fuelRowBg(tone));
                box.addView(row, lp(-1, -2));
            }
        }
        if (!snapshot.information.isEmpty()) {
            TextView label = txt("INFORMACIÓN OEM", 12, BLUE, true);
            label.setPadding(0, dp(16), 0, dp(5));
            box.addView(label);
            for (String info : snapshot.information) {
                TextView row = txt("• " + info, 12, TEXT, false);
                row.setPadding(dp(4), dp(4), dp(4), dp(4));
                box.addView(row);
            }
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Mantenimiento y avisos")
                .setView(scroll).setPositiveButton("CERRAR", null).create();
        showSized(dialog, .72f, .76f);
    }

    private void diagnosticModal() {
        LinearLayout box = vertical();
        box.setBackgroundColor(PANEL);
        box.setPadding(dp(10), dp(4), dp(10), dp(4));
        TextView warning = txt("Modo pasivo. Prueba únicamente con el vehículo detenido y otra persona ayudando.\n\n"
                + "No transmite CAN, no escribe UART y no cambia ajustes OEM.", 12, ACCENT, false);
        warning.setPadding(dp(14), dp(8), dp(14), dp(8));
        box.addView(warning);
        CheckBox logGpsCoordinates = new CheckBox(this);
        logGpsCoordinates.setText("Guardar posición GPS en logs (DEBUG) · permanece activo hasta desmarcar");
        logGpsCoordinates.setTextColor(MUTED);
        logGpsCoordinates.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(11));
        logGpsCoordinates.setButtonTintList(android.content.res.ColorStateList.valueOf(BLUE));
        logGpsCoordinates.setPadding(dp(12), dp(2), dp(12), dp(2));
        logGpsCoordinates.setChecked(gps.isCoordinateLoggingEnabled());
        box.addView(logGpsCoordinates, lp(-1, dp(42)));
        speedLimitDebugButton = dialogButton("");
        updateSpeedLimitDebugButton();
        box.addView(speedLimitDebugButton, lp(-1, dp(48)));
        Button markLimitIncident = dialogButton("MARCAR AHORA · LÍMITE INCORRECTO");
        box.addView(markLimitIncident, lp(-1, dp(48)));
        TextView reportView = txt(diagnostics.buildScreenSummary(), 12, TEXT, false);
        reportView.setTextIsSelectable(true);
        reportView.setPadding(dp(14), dp(8), dp(14), dp(8));
        ScrollView reportScroll = new ScrollView(this);
        reportScroll.addView(reportView);
        box.addView(reportScroll, lp(-1, 0, 1));
        LinearLayout actions = horizontal();
        Button start = dialogButton("INICIAR CORRELACIÓN");
        Button stop = dialogButton("DETENER");
        Button export = dialogButton("EXPORTAR");
        Button permissions = dialogButton("PERMISOS");
        Button share = dialogButton("COMPARTIR");
        actions.addView(start, lp(0, dp(54), 1));
        actions.addView(stop, lp(0, dp(54), 1));
        actions.addView(export, lp(0, dp(54), 1));
        actions.addView(permissions, lp(0, dp(54), 1));
        actions.addView(share, lp(0, dp(54), 1));
        box.addView(actions);
        LinearLayout usbRow = horizontal();
        TextView usbStatus = txt(usbDiagnostics.directorySummary(), 10, MUTED, false);
        usbStatus.setPadding(dp(12), 0, dp(8), 0);
        usbStatus.setGravity(Gravity.CENTER_VERTICAL);
        Button usb = dialogButton(usbCaptureRunning ? "USB DEBUG · ACTIVO" : "USB DEBUG");
        usbRow.addView(usbStatus, lp(0, dp(48), 1));
        usbRow.addView(usb, lp(dp(240), dp(48)));
        box.addView(usbRow);
        LinearLayout extractionRow = horizontal();
        Button exportOem = dialogButton("EXPORTAR RADIO / CAN");
        Button exportFull = dialogButton("EXPORTACIÓN COMPLETA");
        extractionRow.addView(exportOem, lp(0, dp(48), 1));
        extractionRow.addView(exportFull, lp(0, dp(48), 1));
        box.addView(extractionRow);
        LinearLayout inspectRow = horizontal();
        Button inspectCan = dialogButton("DATOS CAN EN VIVO · FUENTES");
        inspectRow.addView(inspectCan, lp(-1, dp(48)));
        box.addView(inspectRow);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Diagnóstico de la unidad")
                .setView(box).setPositiveButton("CERRAR", null).create();
        start.setOnClickListener(v -> chooseCorrelation(dialog, reportView, start, stop));
        stop.setOnClickListener(v -> {
            if (!diagnostics.isCorrelationRunning()) { toast("No hay una sesión activa"); return; }
            if (usbCaptureRunning) {
                if (activeUsbWizard != null) activeUsbWizard.stopAndSave();
                return;
            }
            lastCorrelationReport = diagnostics.stopCorrelation();
            reportView.setText(lastCorrelationReport + "\n\n" + buildDiagnosticReport());
            start.setEnabled(true);
            stop.setEnabled(false);
        });
        export.setOnClickListener(v -> exportDiagnosticNow());
        permissions.setOnClickListener(v -> permissionsModal());
        share.setOnClickListener(v -> shareDiagnostic());
        usb.setOnClickListener(v -> usbDiagnosticMenu(reportView, start, stop, usb, usbStatus));
        exportOem.setOnClickListener(v -> requestOemExport(exportOem));
        exportFull.setOnClickListener(v -> requestFullExport());
        inspectCan.setOnClickListener(v -> canbusInspectorModal());
        speedLimitDebugButton.setOnClickListener(v -> toggleSpeedLimitTransitionDebug());
        markLimitIncident.setOnClickListener(v -> markSpeedLimitIncident());
        logGpsCoordinates.setOnCheckedChangeListener((button, enabled) -> {
            gps.setCoordinateLoggingEnabled(enabled);
            if (!enabled && isSpeedLimitTransitionDebugEnabled()) {
                uiPreferences.edit().putBoolean(KEY_DEBUG_SPEED_LIMIT_TRANSITIONS, false).apply();
                lastSpeedLimitTransitionSignature = "";
                lastSpeedLimitTransitionLabel = "sin dato";
                updateSpeedLimitDebugButton();
                toast("Debug de cambios de límite desactivado al quitar las coordenadas");
            }
            button.setTextColor(enabled ? ACCENT : MUTED);
            toast(enabled ? "Registro de posición GPS activado" : "Registro de posición GPS desactivado");
        });
        dialog.setOnShowListener(v -> {
            stop.setEnabled(diagnostics.isCorrelationRunning());
            start.setEnabled(!diagnostics.isCorrelationRunning());
            resize(dialog, .86f, .84f);
        });
        dialog.show();
    }

    private void canbusInspectorModal() {
        LinearLayout box = vertical();
        box.setBackgroundColor(PANEL);
        box.setPadding(dp(10), dp(6), dp(10), dp(6));

        TextView note = txt("Vista independiente de la selección automática. Muestra los campos que cada fuente "
                + "publica ahora; en CAN OEM se detallan los tres Parcel verificados del servicio de esta radio. "
                + "No transmite ni modifica nada.", 12, MUTED, false);
        note.setPadding(dp(12), dp(6), dp(12), dp(8));
        box.addView(note);

        LinearLayout selectorRow = horizontal();
        TextView sourceLabel = txt("FUENTE", 11, BLUE, true);
        sourceLabel.setGravity(Gravity.CENTER_VERTICAL);
        selectorRow.addView(sourceLabel, lp(dp(74), dp(48)));
        String[] sources = {"CAN OEM", "JCRK01 / CYA", "Android Automotive", "GPS"};
        Spinner sourceSpinner = new Spinner(this);
        ArrayAdapter<String> sourceAdapter = new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_item, sources) {
            @Override public View getView(int position, View convertView, android.view.ViewGroup parent) {
                TextView view = (TextView) super.getView(position, convertView, parent);
                view.setTextColor(TEXT);
                view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(12));
                view.setGravity(Gravity.CENTER_VERTICAL);
                return view;
            }

            @Override public View getDropDownView(int position, View convertView, android.view.ViewGroup parent) {
                TextView view = (TextView) super.getDropDownView(position, convertView, parent);
                view.setTextColor(TEXT);
                view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(12));
                view.setBackgroundColor(PANEL2);
                view.setPadding(dp(12), dp(8), dp(12), dp(8));
                return view;
            }
        };
        sourceAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sourceSpinner.setAdapter(sourceAdapter);
        sourceSpinner.setBackground(slotBg());
        selectorRow.addView(sourceSpinner, lp(0, dp(48), 1));
        CheckBox includeZero = new CheckBox(this);
        includeZero.setText("Mostrar 0");
        includeZero.setTextColor(MUTED);
        includeZero.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(11));
        includeZero.setButtonTintList(android.content.res.ColorStateList.valueOf(BLUE));
        selectorRow.addView(includeZero, lp(dp(120), dp(48)));
        box.addView(selectorRow);

        TextView updated = txt("Actualizando cada segundo…", 10, MUTED, false);
        updated.setPadding(dp(12), dp(4), dp(12), dp(4));
        box.addView(updated);
        TextView content = txt("", 12, TEXT, false);
        content.setTextIsSelectable(true);
        content.setTypeface(Typeface.MONOSPACE);
        content.setPadding(dp(14), dp(10), dp(14), dp(16));
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(PANEL2);
        scroll.addView(content);
        box.addView(scroll, lp(-1, 0, 1));

        final Runnable[] refresh = new Runnable[1];
        Runnable update = () -> {
            String source = String.valueOf(sourceSpinner.getSelectedItem());
            content.setText(vehicleData.debugSourceReport(source, includeZero.isChecked()));
            updated.setText("Fuente: " + source + " · lectura visual actualizada "
                    + new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date()));
        };
        refresh[0] = new Runnable() {
            @Override public void run() {
                if (!dialogShowing(sourceSpinner)) return;
                update.run();
                handler.postDelayed(this, 1_000L);
            }
        };
        sourceSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { update.run(); }
            @Override public void onNothingSelected(AdapterView<?> parent) { update.run(); }
        });
        includeZero.setOnCheckedChangeListener((buttonView, isChecked) -> update.run());

        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Datos CAN y procedencia")
                .setView(box).setPositiveButton("CERRAR", null).create();
        dialog.setOnShowListener(ignored -> {
            resize(dialog, .86f, .84f);
            update.run();
            handler.post(refresh[0]);
        });
        dialog.setOnDismissListener(ignored -> handler.removeCallbacks(refresh[0]));
        dialog.show();
    }

    private boolean dialogShowing(Spinner sourceSpinner) {
        return sourceSpinner != null && sourceSpinner.getWindowToken() != null;
    }

    private void usbDiagnosticMenu(TextView reportView, Button start, Button stop, Button usb,
                                   TextView usbStatus) {
        if (!usbDiagnostics.hasDirectoryPermission()) {
            new AlertDialog.Builder(this).setTitle("Preparar memoria USB")
                    .setMessage(usbDiagnostics.removableVolumeDescription() + "\n\n"
                            + "Android abrirá su selector de carpetas. Elige una carpeta de la memoria USB y pulsa "
                            + "USAR ESTA CARPETA. La app no solicita acceso al resto del almacenamiento.")
                    .setPositiveButton("SELECCIONAR USB", (d, w) -> selectUsbDirectory(true))
                    .setNeutralButton("VER CANDIDATOS", (d, w) -> showStoredCandidates())
                    .setNegativeButton("CANCELAR", null).show();
            return;
        }
        String[] options = usbCaptureRunning
                ? new String[]{"Detener y guardar captura", "Guardar snapshot ahora"}
                : new String[]{"Exportar datos OEM (solo lectura)",
                "Exportar inventario completo + todas las APK", "Abrir asistente visual",
                "Ver candidatos guardados", "Guardar informe ahora", "Cambiar carpeta USB",
                "Olvidar autorización USB"};
        new AlertDialog.Builder(this).setTitle("USB DEBUG")
                .setItems(options, (d, which) -> {
                    if (usbCaptureRunning) {
                        if (which == 0) {
                            if (activeUsbWizard != null) activeUsbWizard.stopAndSave();
                        }
                        else if (which == 1) saveUsbSnapshot();
                    } else {
                        if (which == 0) requestOemExport(null);
                        else if (which == 1) requestFullExport();
                        else if (which == 2) showUsbDebugWizard(reportView, start, stop, usb, usbStatus);
                        else if (which == 3) showStoredCandidates();
                        else if (which == 4) saveUsbSnapshot();
                        else if (which == 5) selectUsbDirectory(false);
                        else {
                            usbDiagnostics.forgetDirectory();
                            usbStatus.setText(usbDiagnostics.directorySummary());
                            toast("Autorización USB eliminada");
                        }
                    }
                }).setNegativeButton("CANCELAR", null).show();
    }

    private void showStoredCandidates() {
        ScrollView scroll = new ScrollView(this);
        TextView content = txt(diagnostics.storedCandidateReport(), 12, TEXT, false);
        content.setTextIsSelectable(true);
        content.setPadding(dp(18), dp(12), dp(18), dp(18));
        scroll.addView(content);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Candidatos guardados · " + diagnostics.storedCandidateCount())
                .setView(scroll)
                .setPositiveButton("CERRAR", null)
                .setNeutralButton("BORRAR HISTORIAL", null)
                .create();
        dialog.setOnShowListener(ignored -> {
            resize(dialog, .82f, .82f);
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v ->
                    new AlertDialog.Builder(this)
                            .setTitle("¿Borrar candidatos guardados?")
                            .setMessage("Se eliminará el historial interno. Los TXT ya exportados a la USB no se modifican.")
                            .setPositiveButton("BORRAR", (confirm, which) -> {
                                diagnostics.clearStoredCandidates();
                                content.setText(diagnostics.storedCandidateReport());
                                dialog.setTitle("Candidatos guardados · 0");
                                toast("Historial interno eliminado");
                            })
                            .setNegativeButton("CANCELAR", null)
                            .show());
        });
        dialog.show();
    }

    private void showUsbDebugWizard(TextView reportView, Button start, Button stop, Button usb,
                                    TextView usbStatus) {
        if (diagnostics.isCorrelationRunning()) {
            toast("Detén primero la sesión de correlación actual");
            return;
        }
        activeUsbWizard = new UsbDebugWizardDialog(this, diagnostics, usbDiagnostics,
                new UsbDebugWizardDialog.Host() {
                    @Override public String buildBaseReport() { return buildDiagnosticReport(); }

                    @Override public void ensureDiagnosticSourcesStarted() {
                        diagnostics.startPassiveProbe();
                        vehicleData.start();
                    }

                    @Override public void stopDiagnosticSourcesIfBackground() {
                        if (!foreground) {
                            diagnostics.stopPassiveProbe();
                            vehicleData.stop();
                        }
                    }

                    @Override public void onCaptureStateChanged(boolean running, String status) {
                        runOnUiThread(() -> {
                            usbCaptureRunning = running;
                            if (usb != null) usb.setText(running ? "USB DEBUG · ACTIVO" : "USB DEBUG");
                            if (usbStatus != null) usbStatus.setText(status);
                            if (start != null) start.setEnabled(!running);
                            if (stop != null) stop.setEnabled(running || diagnostics.isCorrelationRunning());
                        });
                    }

                    @Override public void onFinished(String finalCorrelationReport) {
                        runOnUiThread(() -> {
                            lastCorrelationReport = finalCorrelationReport;
                            if (reportView != null) reportView.setText(lastCorrelationReport + "\n\n"
                                    + buildDiagnosticReport());
                        });
                    }

                    @Override public void message(String value) { runOnUiThread(() -> toast(value)); }
                }, PANEL, PANEL2, TEXT, MUTED, LINE, BLUE, ACCENT);
        activeUsbWizard.showPlanPicker();
    }

    private void saveUsbSnapshot() {
        usbDiagnostics.saveReport("snapshot", buildUsbSnapshotReport(),
                this::usbCallback);
    }

    private void exportDiagnosticNow() {
        if (usbDiagnostics.hasDirectoryPermission()) {
            saveUsbSnapshot();
            return;
        }
        exportSnapshotAfterPicker = true;
        new AlertDialog.Builder(this)
                .setTitle("Autorizar memoria USB")
                .setMessage("Para EXPORTAR se necesita seleccionar una carpeta escribible de la USB. "
                        + "Se guardará el informe actual y el registro de sesión e87_runtime_session.log.")
                .setPositiveButton("SELECCIONAR USB", (d, w) -> selectUsbDirectory(false))
                .setNegativeButton("CANCELAR", (d, w) -> exportSnapshotAfterPicker = false)
                .show();
    }

    private void requestOemExport(Button trigger) {
        if (!usbDiagnostics.hasDirectoryPermission()) {
            exportOemAfterPicker = true;
            exportFullAfterPicker = false;
            startUsbCaptureAfterPicker = false;
            new AlertDialog.Builder(this)
                    .setTitle("Autorizar memoria USB")
                    .setMessage("Primero elige la carpeta IDRIVE_DEBUG de la memoria USB. Después volverá a "
                            + "aparecer la confirmación de exportación OEM.")
                    .setPositiveButton("SELECCIONAR USB", (d, w) -> selectUsbDirectory(false))
                    .setNegativeButton("CANCELAR", (d, w) -> exportOemAfterPicker = false)
                    .show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Exportar información OEM")
                .setMessage("Se guardará un inventario legible y se copiarán los APK instalados relacionados con "
                        + "CAN/vehículo: CAN, servicios, consumidores, launcher, radio y ajustes.\n\n"
                        + "La app no los ejecuta, no consulta el proveedor CAN, no enlaza CarService y no escribe "
                        + "CAN, UART ni ajustes OEM. Los APK no deben publicarse en GitHub.")
                .setPositiveButton("EXPORTAR A USB", (d, w) -> performOemExport(trigger))
                .setNeutralButton("EXPORTAR TODO", (d, w) -> requestFullExport())
                .setNegativeButton("CANCELAR", null)
                .show();
    }

    private void requestFullExport() {
        if (!usbDiagnostics.hasDirectoryPermission()) {
            exportFullAfterPicker = true;
            exportOemAfterPicker = false;
            startUsbCaptureAfterPicker = false;
            new AlertDialog.Builder(this)
                    .setTitle("Autorizar memoria USB")
                    .setMessage("Elige la carpeta IDRIVE_DEBUG de la USB de 20 GB. Después volverá a aparecer la "
                            + "confirmación de inventario completo.")
                    .setPositiveButton("SELECCIONAR USB", (d, w) -> selectUsbDirectory(false))
                    .setNegativeButton("CANCELAR", (d, w) -> exportFullAfterPicker = false)
                    .show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Exportación completa de la radio")
                .setMessage("Se inventariarán todos los paquetes, componentes, permisos, funciones, bibliotecas y "
                        + "datos públicos de compilación. También se copiarán todos los APK y splits legibles.\n\n"
                        + "Puede tardar varios minutos. Límite de seguridad: 16 GB en total y 2 GB por archivo. "
                        + "No incluye datos privados, cuentas, bases de datos, particiones, MCU ni firmware interno "
                        + "Hiworld. No retires la USB hasta ver el resultado.")
                .setPositiveButton("COPIAR TODO A USB", (d, w) -> performFullExport())
                .setNegativeButton("CANCELAR", null)
                .show();
    }

    private void performFullExport() {
        AlertDialog progress = new AlertDialog.Builder(this)
                .setTitle("Preparando inventario completo")
                .setMessage("Analizando paquetes y copiando APK a la USB. Puede tardar varios minutos.\n\n"
                        + "Mantén iDrive abierto y no desconectes la memoria.")
                .setCancelable(false)
                .create();
        progress.show();
        Thread prepare = new Thread(() -> {
            OemPackageInspector.FullExportPlan plan = diagnostics.buildFullExportPlan();
            String report = plan.report + "\n\nDATOS CAN/ORDENADOR DE A BORDO\n\n"
                    + diagnostics.buildOemExportReport() + "\n\n" + vehicleData.diagnosticReport();
            usbDiagnostics.exportFullPackageBundle(report, plan.artifacts, (success, message) ->
                    runOnUiThread(() -> {
                        if (progress.isShowing()) progress.dismiss();
                        new AlertDialog.Builder(this)
                                .setTitle(success ? "Copia completa terminada" : "Copia completa incompleta")
                                .setMessage(message + "\n\nPaquetes visibles: " + plan.packageCount
                                        + " · datos APK candidatos: " + formatStorageBytes(plan.readableBytes)
                                        + (success ? "\n\nEnvíame e87_firmware_inventory, e87_firmware_export_result "
                                        + "y los oem_*.apk. No publiques los APK OEM en GitHub."
                                        : "\n\nConsulta el informe de recuperación y repite con la USB conectada."))
                                .setPositiveButton("ACEPTAR", null)
                                .show();
                    }));
        }, "e87-full-firmware-export");
        prepare.setPriority(Thread.MIN_PRIORITY);
        prepare.start();
    }

    private static String formatStorageBytes(long bytes) {
        if (bytes >= 1024L * 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.2f GB", bytes / (1024d * 1024d * 1024d));
        }
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024d * 1024d));
    }

    private void performOemExport(Button trigger) {
        if (trigger != null) {
            trigger.setEnabled(false);
            trigger.setText("EXPORTANDO…");
        }
        Thread prepare = new Thread(() -> {
            String report = diagnostics.buildOemExportReport()
                    + "\n\nINFORME GENERAL DE LA APP\n\n" + buildDiagnosticReport();
            usbDiagnostics.exportOemBundle(report, diagnostics.oemExportArtifacts(), (success, message) ->
                    runOnUiThread(() -> {
                        if (trigger != null) {
                            trigger.setEnabled(true);
                            trigger.setText("EXPORTAR RADIO / CAN");
                        }
                        new AlertDialog.Builder(this)
                                .setTitle(success ? "Exportación terminada" : "Exportación incompleta")
                                .setMessage(message + (success
                                        ? "\n\nExpulsa la USB de forma segura y envíame los archivos e87_oem_inventory, "
                                        + "e87_oem_export_result y los oem_*.apk para analizarlos."
                                        : "\n\nEl informe de recuperación permanece en el almacenamiento interno de la app."))
                                .setPositiveButton("ACEPTAR", null)
                                .show();
                    }));
        }, "e87-oem-export-prepare");
        prepare.setPriority(Thread.MIN_PRIORITY);
        prepare.start();
    }

    private void selectUsbDirectory(boolean beginCaptureAfterSelection) {
        startUsbCaptureAfterPicker = beginCaptureAfterSelection;
        try { startActivityForResult(usbDiagnostics.directoryPickerIntent(), REQUEST_USB_DIAGNOSTIC_DIRECTORY); }
        catch (Exception error) { toast("La radio no dispone de selector de almacenamiento: " + error.getMessage()); }
    }

    private String buildUsbSnapshotReport() {
        return "IDRIVE USB DEBUG · SNAPSHOT · JCRK01/CYA · SOLO LECTURA\n"
                + "Incluye eventos observados por iDrive y el registro de sesión actual. "
                + "La exportación adjunta además todos los logs de sesión conservados.\n"
                + "Android no concede a esta app acceso general al logcat del sistema ni a logs privados de otras apps; "
                + "por ello no equivale a una imagen completa de los logs internos de la radio.\n"
                + "No contiene tramas CAN/UART ni códigos propietarios confirmados.\n\n"
                + buildDiagnosticReport()
                + (lastCorrelationReport.isEmpty() ? "" : "\n\n" + lastCorrelationReport);
    }

    private void usbCallback(boolean success, String message) {
        runOnUiThread(() -> toast(message));
    }

    private void chooseCorrelation(AlertDialog dialog, TextView reportView, Button start, Button stop) {
        String[] options = {"Luces: apagadas / cruce / largas", "Freno de mano", "Puerta del conductor",
                "Cinturón del conductor", "Temperatura exterior", "Ventilador climatizador",
                "PDC / marcha atrás", "Otra señal"};
        new AlertDialog.Builder(this).setTitle("¿Qué vas a probar?").setItems(options, (d, which) -> {
            diagnostics.startCorrelation(options[which]);
            reportView.setText(diagnostics.correlationState() + "\n\n" + buildDiagnosticReport());
            start.setEnabled(false);
            stop.setEnabled(true);
            toast("Captura iniciada: " + options[which]);
        }).setNegativeButton("CANCELAR", null).show();
    }

    private void quickAppsModal() {
        GridLayout grid = quickGridForDialog();
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Aplicaciones")
                .setMessage("Pulsa + para elegir una app instalada. Mantén pulsado para cambiar o eliminar.")
                .setView(grid).setPositiveButton("CERRAR", (d, w) -> refreshQuick()).create();
        showSized(dialog, .80f, .76f);
    }

    private GridLayout quickGridForDialog() {
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(3);
        grid.setRowCount(2);
        grid.setPadding(dp(12), dp(10), dp(12), dp(10));
        for (int i = 0; i < 6; i++) {
            String key = "quick_" + i;
            String pkg = apps.getPackage(key);
            TextView cell = txt(pkg == null ? "+\nAñadir app" : "▣\n" + apps.label(pkg), 14,
                    pkg == null ? ACCENT : TEXT, true);
            cell.setGravity(Gravity.CENTER);
            cell.setBackground(slotBg());
            cell.setOnClickListener(v -> {
                String selected = apps.getPackage(key);
                if (selected == null) appPicker(key, "Acceso rápido"); else launchKey(key);
            });
            cell.setOnLongClickListener(v -> { quickOptions(key, apps.getPackage(key)); return true; });
            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = 0; params.height = 0;
            params.columnSpec = GridLayout.spec(i % 3, 1, 1f);
            params.rowSpec = GridLayout.spec(i / 3, 1, 1f);
            params.setMargins(dp(5), dp(5), dp(5), dp(5));
            grid.addView(cell, params);
        }
        return grid;
    }

    private void settingsModal() {
        String[] options = {"Datos del vehículo", "Gasolineras: combustible y radio",
                "Accesos rápidos", "Cambiar Multimedia", "Cambiar Radio", "Cambiar Navegación",
                "Cambiar Android Auto", "Cambiar Teléfono / Bluetooth",
                "Diagnóstico JCRK01/CYA", "Modo día / noche", "Restaurar configuración",
                "TomTom: tráfico y límites conectados"};
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Ajustes iDrive")
                .setItems(options, (d, which) -> {
                    switch (which) {
                        case 0: vehicleModal(); break;
                        case 1: fuelSettingsModal(); break;
                        case 2: quickAppsModal(); break;
                        case 3: appPicker("media", "Multimedia"); break;
                        case 4: appPicker("radio", "Radio"); break;
                        case 5: appPicker("nav", "Navegación"); break;
                        case 6: appPicker("auto", "Android Auto / S-Play"); break;
                        case 7: appPicker("phone", "Teléfono / Bluetooth"); break;
                        case 8: diagnosticModal(); break;
                        case 9: themeModeModal(); break;
                        case 10:
                            apps.clearAll();
                            vehiclePreferences.edit().clear().apply();
                            uiPreferences.edit().clear().apply();
                            getSharedPreferences("fuel_widget", MODE_PRIVATE).edit().clear().apply();
                            fuelStations.configure(FuelStationProvider.DEFAULT_PRODUCT_ID,
                                    FuelStationProvider.DEFAULT_RADIUS_KM);
                            applyPalette();
                            buildUi();
                            autoDetectApps();
                            refreshAll();
                            break;
                        case 11: tomTomTrafficModal(); break;
                    }
                }).setNegativeButton("CERRAR", null).create();
        showSized(dialog, .74f, .84f);
    }

    private void fuelSettingsModal() {
        String[] labels = new String[FuelStationProvider.FUELS.length];
        int current = 0;
        int productId = fuelStations.getProductId();
        for (int i = 0; i < FuelStationProvider.FUELS.length; i++) {
            labels[i] = FuelStationProvider.FUELS[i].label;
            if (FuelStationProvider.FUELS[i].productId == productId) current = i;
        }
        final int[] selected = {current};
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Combustible · radio actual " + fuelStations.getRadiusKm() + " km")
                .setSingleChoiceItems(labels, current, (d, which) -> selected[0] = which)
                .setPositiveButton("ELEGIR RADIO", (d, w) -> fuelRadiusModal(
                        FuelStationProvider.FUELS[selected[0]].productId))
                .setNegativeButton("CANCELAR", null).create();
        showSized(dialog, .68f, .88f);
    }

    private void fuelRadiusModal(int productId) {
        int[] radii = {3, 5, 7, 10, 15, 20, 30, 50};
        String[] labels = new String[radii.length];
        int current = 2;
        for (int i = 0; i < radii.length; i++) {
            labels[i] = radii[i] + " km" + (radii[i] == FuelStationProvider.DEFAULT_RADIUS_KM
                    ? " · predeterminado" : "");
            if (radii[i] == fuelStations.getRadiusKm()) current = i;
        }
        final int[] selected = {current};
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Radio desde la posición GPS")
                .setSingleChoiceItems(labels, current, (d, which) -> selected[0] = which)
                .setPositiveButton("APLICAR", (d, w) -> {
                    fuelStations.configure(productId, radii[selected[0]]);
                    toast("Gasolineras configuradas en " + radii[selected[0]] + " km");
                }).setNegativeButton("CANCELAR", null).create();
        showSized(dialog, .65f, .78f);
    }

    private void themeModeModal() {
        String[] modes = {"Automático (hora local)", "Día", "Noche"};
        String current = uiPreferences.getString("theme_mode", "auto");
        int checked = "day".equals(current) ? 1 : "night".equals(current) ? 2 : 0;
        final int[] selected = {checked};
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Modo de interfaz")
                .setSingleChoiceItems(modes, checked, (d, which) -> selected[0] = which)
                .setPositiveButton("APLICAR", (d, w) -> {
                    uiPreferences.edit().putString("theme_mode", selected[0] == 1 ? "day" : selected[0] == 2 ? "night" : "auto").apply();
                    applyPalette();
                    buildUi();
                    refreshAll();
                }).setNegativeButton("CANCELAR", null).create();
        showSized(dialog, .70f, .55f);
    }

    private void permissionsModal() {
        boolean locationGranted = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean bluetoothGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        String network = fuelStations == null ? "sin comprobar" : fuelStations.networkLabel();
        String message = "Ubicación precisa: " + (locationGranted ? "concedida" : "pendiente") + "\n"
                + "Bluetooth: " + (bluetoothGranted ? "concedido/no necesario" : "pendiente") + "\n"
                + "Red de Android: " + network + "\n"
                + "Internet: permiso normal concedido al instalar.\n\n"
                + "La ubicación se usa para GPS, límites y gasolineras. Bluetooth solo se consulta "
                + "para el estado del teléfono. La conexión a Internet depende del Wi-Fi o del "
                + "punto de acceso del teléfono.";
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Permisos de iDrive")
                .setMessage(message)
                .setPositiveButton(locationGranted && bluetoothGranted ? "PERMISOS OK" : "CONCEDER UBICACIÓN",
                        (d, w) -> requestLocationIfNeeded())
                .setNegativeButton("AJUSTES DE APP", (d, w) -> openAppDetailsSettings())
                .create();
        showSized(dialog, .68f, .48f);
    }

    private void openAppDetailsSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception ignored) {
            toast("No se pudo abrir los ajustes de esta aplicación");
        }
    }

    private void appPicker(String key, String title) {
        java.util.List<AppRepository.LaunchableApp> available = apps.launchableApps();
        ScrollView scroll = new ScrollView(this);
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(3);
        grid.setPadding(dp(10), dp(10), dp(10), dp(10));
        scroll.addView(grid);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Elegir aplicación · " + title)
                .setMessage("La app se guarda por paquete y actividad. La elección manual prevalece sobre la detección automática.")
                .setView(scroll).setNegativeButton("QUITAR ASIGNACIÓN", (d, w) -> { apps.assign(key, null, true); refreshAll(); })
                .setNeutralButton("CANCELAR", null).create();
        for (AppRepository.LaunchableApp app : available) {
            LinearLayout cell = vertical();
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(dp(5), dp(7), dp(5), dp(7));
            cell.setBackground(slotBg());
            ImageView icon = new ImageView(this);
            icon.setImageDrawable(app.icon);
            cell.addView(icon, lp(dp(46), dp(46)));
            TextView label = txt(app.label, 11, TEXT, false);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(2);
            cell.addView(label, lp(-1, dp(38)));
            cell.setOnClickListener(v -> { apps.assign(key, app, true); dialog.dismiss(); refreshAll(); });
            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = 0;
            params.height = dp(96);
            params.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1, 1f);
            params.setMargins(dp(4), dp(4), dp(4), dp(4));
            grid.addView(cell, params);
        }
        showSized(dialog, .82f, .84f);
    }

    private void quickOptions(String key, String pkg) {
        if (pkg == null) { appPicker(key, "Acceso rápido"); return; }
        new AlertDialog.Builder(this).setTitle(apps.label(pkg))
                .setItems(new String[]{"Abrir", "Cambiar aplicación", "Eliminar acceso"}, (d, which) -> {
                    if (which == 0) launchKey(key);
                    else if (which == 1) appPicker(key, "Acceso rápido");
                    else { apps.assign(key, null, true); refreshAll(); }
                }).show();
    }

    private void autoDetectApps() {
        boolean missing = false;
        for (String role : AppRepository.ROLES) {
            if (apps.getPackage(role) == null && !apps.isManual(role)) { missing = true; break; }
        }
        if (!missing) return;
        java.util.Map<String, AppRepository.LaunchableApp> detectedRoles = apps.detectRoles();
        for (String role : AppRepository.ROLES) {
            if (apps.getPackage(role) == null && !apps.isManual(role)) {
                AppRepository.LaunchableApp detected = detectedRoles.get(role);
                if (detected != null) apps.assign(role, detected, false);
            }
        }
    }

    private Bitmap decodeSampledResource(int resource, int requestedWidth, int requestedHeight) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeResource(getResources(), resource, bounds);
        int sample = 1;
        while (bounds.outWidth / (sample * 2) >= requestedWidth
                && bounds.outHeight / (sample * 2) >= requestedHeight) sample *= 2;
        BitmapFactory.Options decoded = new BitmapFactory.Options();
        decoded.inSampleSize = sample;
        decoded.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeResource(getResources(), resource, decoded);
    }

    private void addMenu(LinearLayout side, String title, String role, int icon, boolean selected) {
        View item = menuItem(title, icon, selected);
        item.setOnClickListener(v -> launchRole(role));
        item.setOnLongClickListener(v -> { appPicker(role, title); return true; });
        side.addView(item, lp(-1, 0, 1));
    }

    private View menuItem(String label, int icon, boolean selected) {
        LinearLayout item = horizontal();
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(dp(18), 0, dp(8), 0);
        item.setBackground(selected ? selectedMenuBg() : menuBg());
        ImageView iconView = new ImageView(this);
        iconView.setImageResource(icon);
        iconView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        item.addView(iconView, lp(dp(34), dp(34)));
        TextView labelView = txt(label, 16, TEXT, false);
        labelView.setPadding(dp(12), 0, 0, 0);
        labelView.setGravity(Gravity.CENTER_VERTICAL);
        item.addView(labelView, lp(0, -1, 1));
        return item;
    }

    private void launchRole(String role) {
        if (apps.getPackage(role) == null) appPicker(role, role);
        else launchKey(role);
    }

    private void launchKey(String key) {
        Intent intent = apps.launchIntent(key);
        if (intent == null) {
            toast("La app asignada no está disponible");
            appPicker(key, "Cambiar aplicación");
            return;
        }
        try { startActivity(intent); }
        catch (Exception e) { toast("No se puede abrir la app asignada"); appPicker(key, "Cambiar aplicación"); }
    }

    private void requestLocationIfNeeded() {
        boolean locationMissing = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED;
        boolean bluetoothMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED;
        if (locationMissing || bluetoothMissing) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                        Manifest.permission.BLUETOOTH_CONNECT}, 100);
            } else {
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}, 100);
            }
        } else requestCarSpeedIfNeeded();
    }

    private void requestCarSpeedIfNeeded() {
        if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)) return;
        String[] permissions = {"android.car.permission.CAR_SPEED", "android.car.permission.CAR_ENERGY",
                "android.car.permission.CAR_MILEAGE_3P"};
        java.util.List<String> missing = new java.util.ArrayList<>();
        for (String permission : permissions) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) missing.add(permission);
        }
        if (missing.isEmpty()) return;
        if (uiPreferences.getBoolean("asked_car_speed", false)) return;
        uiPreferences.edit().putBoolean("asked_car_speed", true).apply();
        requestPermissions(missing.toArray(new String[0]), 101);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_USB_DIAGNOSTIC_DIRECTORY) return;
        boolean begin = startUsbCaptureAfterPicker;
        boolean exportOem = exportOemAfterPicker;
        boolean exportFull = exportFullAfterPicker;
        boolean exportSnapshot = exportSnapshotAfterPicker;
        boolean exportLogs = exportLogsAfterPicker;
        boolean exportAutoBundle = exportAutoBundleAfterPicker;
        startUsbCaptureAfterPicker = false;
        exportOemAfterPicker = false;
        exportFullAfterPicker = false;
        exportSnapshotAfterPicker = false;
        exportLogsAfterPicker = false;
        exportAutoBundleAfterPicker = false;
        if (resultCode != RESULT_OK || !usbDiagnostics.acceptDirectoryResult(data)) {
            toast("No se autorizó una carpeta escribible para USB DEBUG");
            return;
        }
        toast("Carpeta de diagnóstico autorizada");
        if (begin) showUsbDebugWizard(null, null, null, null, null);
        else if (exportOem) requestOemExport(null);
        else if (exportFull) requestFullExport();
        else if (exportSnapshot) saveUsbSnapshot();
        else if (exportLogs) usbDiagnostics.exportSessionLogs(this::usbCallback);
        else if (exportAutoBundle) usbDiagnostics.saveReport("usb_auto", buildUsbSnapshotReport(), this::usbCallback);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                                     int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 100) {
            gps.stop();
            if (foreground) gps.start();
            bluetoothState.stop();
            bluetoothState.start();
            vehicleData.stop();
            vehicleData.start();
            requestCarSpeedIfNeeded();
        } else if (requestCode == 101) {
            vehicleData.stop();
            vehicleData.start();
        }
    }

    private void startClock() {
        final long[] lastRenderedMinute = {-1L};
        handler.post(new Runnable() {
            @Override public void run() {
                Date now = new Date();
                long minute = now.getTime() / 60_000L;
                if (minute != lastRenderedMinute[0]) {
                    lastRenderedMinute[0] = minute;
                    clock.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(now));
                    date.setText(new SimpleDateFormat("EEEE, d MMMM yyyy", new Locale("es", "ES"))
                            .format(now).toUpperCase(new Locale("es", "ES")));
                }
                if (foreground) {
                    if (bridgeMediaCapturedAt > 0L) refreshQuick();
                    checkRemovableUsb();
                    refreshRadioWidget();
                    if (whereAmI != null && gps != null && gps.getLastLocation() == null) {
                        whereAmI.locationUnavailable();
                    }
                }
                handler.postDelayed(this, 5_000L);
            }
        });
    }

    private void checkRemovableUsb() {
        if (usbDiagnostics == null) return;
        boolean mounted = usbDiagnostics.removableVolumeMounted();
        if (!usbMountStateInitialized) {
            usbMountStateInitialized = true;
            usbWasMounted = mounted;
            if (mounted) offerUsbLogCopy();
            return;
        }
        if (mounted && !usbWasMounted) {
            usbWasMounted = true;
            usbPromptedForCurrentMount = false;
            offerUsbLogCopy();
        } else if (!mounted && usbWasMounted) {
            usbWasMounted = false;
            usbPromptedForCurrentMount = false;
        }
    }

    private void offerUsbLogCopy() {
        if (!foreground || isFinishing() || usbPromptedForCurrentMount) return;
        usbPromptedForCurrentMount = true;
        AppSessionLog.event("USB", "Memoria extraíble detectada; solicitando consentimiento para exportar logs");
        new AlertDialog.Builder(this).setTitle("USB detectado")
                .setMessage("¿Quieres copiar ahora todos los logs de sesión de iDrive y el informe de diagnóstico "
                        + "a la memoria USB? Se incluirán las sesiones conservadas y los eventos Jancar y Android "
                        + "que la app haya podido registrar. La radio seguirá funcionando normalmente si eliges No.")
                .setPositiveButton("SÍ, COPIAR", (dialog, which) -> exportAutomaticUsbBundle())
                .setNegativeButton("NO", (dialog, which) ->
                        AppSessionLog.event("USB", "Usuario rechazó exportación automática; funcionamiento normal"))
                .setOnCancelListener(dialog ->
                        AppSessionLog.event("USB", "Diálogo de exportación cancelado; funcionamiento normal"))
                .show();
    }

    private void exportAutomaticUsbBundle() {
        if (!usbDiagnostics.hasDirectoryPermission()) {
            exportAutoBundleAfterPicker = true;
            exportOemAfterPicker = false;
            exportFullAfterPicker = false;
            exportSnapshotAfterPicker = false;
            exportLogsAfterPicker = false;
            startUsbCaptureAfterPicker = false;
            new AlertDialog.Builder(this).setTitle("Elegir carpeta USB")
                    .setMessage("Android necesita autorización para escribir en la memoria. Selecciona la carpeta IDRIVE_DEBUG; "
                            + "después se copiarán automáticamente el informe y todos los logs de sesión conservados.")
                    .setPositiveButton("ELEGIR CARPETA", (dialog, which) -> selectUsbDirectory(false))
                    .setNegativeButton("CANCELAR", (dialog, which) -> exportAutoBundleAfterPicker = false)
                    .show();
            return;
        }
        AppSessionLog.event("USB", "Exportación automática consentida; preparando informe y sesiones guardadas");
        usbDiagnostics.saveReport("usb_auto", buildUsbSnapshotReport(), this::usbCallback);
    }

    private void saveDiagnostic(boolean includeCorrelation) {
        try {
            File directory = getExternalFilesDir(null);
            if (directory == null) directory = getFilesDir();
            File output = new File(directory, "e87_diagnostic.txt");
            try (FileWriter writer = new FileWriter(output)) {
                writer.write(buildDiagnosticReport());
                if (includeCorrelation && !lastCorrelationReport.isEmpty()) writer.write("\n\n" + lastCorrelationReport);
                String recovery = usbDiagnostics.recoveryReport();
                if (!recovery.isEmpty()) writer.write("\n\nCOPIA DE RECUPERACIÓN USB DEBUG\n\n" + recovery);
            }
            toast("Diagnóstico guardado en " + output.getAbsolutePath());
        } catch (Exception e) { toast("No se pudo guardar: " + e.getMessage()); }
    }

    private void shareDiagnostic() {
        try {
            File directory = getExternalFilesDir(null);
            if (directory == null) directory = getFilesDir();
            File output = new File(directory, "e87_diagnostic.txt");
            try (FileWriter writer = new FileWriter(output)) {
                writer.write(buildDiagnosticReport());
                if (!lastCorrelationReport.isEmpty()) writer.write("\n\n" + lastCorrelationReport);
                String recovery = usbDiagnostics.recoveryReport();
                if (!recovery.isEmpty()) writer.write("\n\nCOPIA DE RECUPERACIÓN USB DEBUG\n\n" + recovery);
            }
            Uri uri = Uri.parse("content://" + getPackageName() + ".diagnostic/" + output.getName());
            Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Diagnóstico BMW E87 JCRK01/CYA")
                    .putExtra(Intent.EXTRA_TEXT, buildDiagnosticReport())
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, "Compartir diagnóstico"));
        } catch (Exception e) { toast("No se pudo compartir: " + e.getMessage()); }
    }

    private String buildDiagnosticReport() {
        return diagnostics.buildReport() + "\n\n" + vehicleData.diagnosticReport()
                + "\n\n" + oemRadio.diagnosticReport()
                + "\n\n" + fuelStations.networkDiagnostic()
                + "\n\nNAVEGACIÓN DE GASOLINERAS\n"
                + "Destino actual=Google Maps local mediante google.navigation/geo.\n"
                + "\n" + speedLimits.diagnostic()
                + "\n" + dgtSpeeds.diagnostic()
                + "\n" + invive.diagnostic()
                + "\nREGISTRO DE LA SESIÓN ACTUAL\n\n" + AppSessionLog.read();
    }

    private void applyPalette() {
        boolean day = "day".equals(uiPreferences.getString("theme_mode", "auto"))
                || ("auto".equals(uiPreferences.getString("theme_mode", "auto")) && isDayByHour());
        if (day) {
            BG = Color.rgb(2, 8, 15); PANEL = Color.rgb(4, 14, 25); PANEL2 = Color.rgb(10, 27, 45);
            ACCENT = Color.rgb(246, 126, 13); BLUE = Color.rgb(111, 177, 244); TEXT = Color.rgb(242, 245, 248);
            MUTED = Color.rgb(157, 173, 190); LINE = Color.rgb(38, 72, 101);
        } else {
            BG = Color.rgb(1, 5, 10); PANEL = Color.rgb(3, 11, 20); PANEL2 = Color.rgb(7, 21, 36);
            ACCENT = Color.rgb(246, 126, 13); BLUE = Color.rgb(89, 157, 231); TEXT = Color.rgb(240, 243, 247);
            MUTED = Color.rgb(137, 156, 176); LINE = Color.rgb(29, 58, 84);
        }
    }

    private boolean isDayByHour() {
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        return hour >= 7 && hour < 19;
    }

    private void showSized(AlertDialog dialog, float width, float height) {
        dialog.setOnShowListener(v -> resize(dialog, width, height));
        dialog.show();
    }

    private void resize(AlertDialog dialog, float width, float height) {
        Window window = dialog.getWindow();
        if (window != null) {
            android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
            int landscapeWidth = Math.max(metrics.widthPixels, metrics.heightPixels);
            int landscapeHeight = Math.min(metrics.widthPixels, metrics.heightPixels);
            window.setLayout((int) (landscapeWidth * width), (int) (landscapeHeight * height));
        }
    }

    private Button dialogButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(11));
        button.setTextColor(Color.WHITE);
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER);
        button.setIncludeFontPadding(false);
        button.setMinHeight(0);
        button.setMinWidth(0);
        button.setPadding(dp(2), 0, dp(2), 0);
        button.setBackground(slotBg());
        return button;
    }

    private void hideUi() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private LinearLayout vertical() { LinearLayout view = new LinearLayout(this); view.setOrientation(LinearLayout.VERTICAL); return view; }
    private LinearLayout horizontal() { LinearLayout view = new LinearLayout(this); view.setOrientation(LinearLayout.HORIZONTAL); return view; }
    private LinearLayout card() { LinearLayout view = vertical(); view.setPadding(dp(10), dp(8), dp(10), dp(8)); view.setBackground(cardBg()); return view; }
    private TextView txt(String value, float size, int color, boolean bold) { TextView view = new TextView(this); view.setText(value); view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size)); view.setTextColor(color); if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD); return view; }
    private GradientDrawable cardBg() { GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{PANEL2, PANEL, Color.rgb(2, 11, 20)}); g.setCornerRadius(dp(11)); g.setStroke(dp(1), LINE); return g; }
    private GradientDrawable slotBg() { GradientDrawable g = new GradientDrawable(); g.setColor(Color.rgb(9, 22, 34)); g.setCornerRadius(dp(10)); g.setStroke(dp(1), LINE); return g; }
    private GradientDrawable menuBg() { GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{Color.rgb(10, 23, 35), BG}); g.setCornerRadius(dp(8)); g.setStroke(dp(1), Color.rgb(29, 48, 64)); return g; }
    private GradientDrawable selectedMenuBg() { GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{ACCENT, Color.rgb(68, 45, 25), Color.rgb(11, 29, 46), BG, BG}); g.setCornerRadius(dp(8)); g.setStroke(dp(1), Color.rgb(36, 68, 96)); return g; }
    private GradientDrawable headerBg() { GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{Color.rgb(8, 27, 49), Color.rgb(2, 9, 17), Color.rgb(4, 15, 28), Color.rgb(2, 8, 16)}); g.setStroke(dp(1), Color.rgb(29, 71, 113)); return g; }
    private GradientDrawable statusBg() { GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{Color.rgb(7, 22, 38), Color.rgb(2, 10, 19)}); g.setCornerRadius(dp(11)); g.setStroke(dp(1), Color.rgb(29, 64, 95)); return g; }
    private GradientDrawable statusHeadingBg() { GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{Color.rgb(10, 31, 54), Color.rgb(5, 18, 32), Color.TRANSPARENT}); g.setCornerRadius(dp(26)); return g; }
    private GradientDrawable statusBadgeBg() { GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{Color.rgb(38, 84, 137), Color.rgb(6, 21, 40)}); g.setShape(GradientDrawable.OVAL); g.setStroke(dp(1), Color.rgb(72, 126, 181)); return g; }
    private GradientDrawable fuelRowBg(int tone) { GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{Color.rgb(7, 21, 34), Color.rgb(4, 14, 24)}); g.setCornerRadius(dp(7)); g.setStroke(dp(1), Color.argb(115, Color.red(tone), Color.green(tone), Color.blue(tone))); return g; }
    private GradientDrawable sidePanelBg() { GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{Color.rgb(9, 23, 38), Color.rgb(5, 15, 25)}); g.setCornerRadii(new float[]{dp(10), dp(10), dp(28), dp(28), dp(28), dp(28), dp(10), dp(10)}); g.setStroke(dp(1), Color.rgb(24, 50, 72)); return g; }
    private GradientDrawable carPanelBg() { GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{Color.rgb(7, 18, 29), BG}); g.setCornerRadius(dp(8)); return g; }
    private LinearLayout.LayoutParams lp(int width, int height) { return new LinearLayout.LayoutParams(width, height); }
    private LinearLayout.LayoutParams lp(int width, int height, float weight) { return new LinearLayout.LayoutParams(width, height, weight); }
    private FrameLayout.LayoutParams frameLp(int width, int height, int gravity) { FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, height); params.gravity = gravity; return params; }
    /**
     * The target is a fixed 16:9 automotive canvas. Some head units expose 1280×720
     * at mdpi while others advertise phone-like densities; scaling by density would
     * make the same physical panel overflow. Keep this dashboard tied to pixels of
     * the available 1280×720 design canvas instead.
     */
    private float uiScale() {
        android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
        return Math.min(metrics.widthPixels / 1280f, metrics.heightPixels / 720f);
    }
    private float px(float designPixels) { return designPixels * uiScale(); }
    private int dp(int value) { return (int) (px(value) + .5f); }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }

    /** Decorative map surface only; it deliberately contains no simulated route or position. */
    private static final class NavigationPreviewView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrow = new Path();

        NavigationPreviewView(Context context) { super(context); }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            canvas.drawColor(Color.rgb(5, 20, 32));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, h * .012f));
            paint.setColor(Color.rgb(18, 43, 57));
            float[] xs = {.12f, .31f, .55f, .76f, .91f};
            for (float x : xs) canvas.drawLine(w * x, 0, w * (x - .18f), h, paint);
            float[] ys = {.18f, .43f, .69f, .86f};
            for (float y : ys) canvas.drawLine(0, h * y, w, h * (y + .08f), paint);
            paint.setColor(Color.rgb(24, 64, 88));
            paint.setStrokeWidth(Math.max(2f, h * .02f));
            canvas.drawLine(w * .72f, 0, w * .55f, h, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(234, 240, 246));
            arrow.reset();
            arrow.moveTo(w * .50f, h * .22f);
            arrow.lineTo(w * .38f, h * .78f);
            arrow.lineTo(w * .51f, h * .68f);
            arrow.lineTo(w * .62f, h * .79f);
            arrow.close();
            canvas.drawPath(arrow, paint);
        }
    }

    /** Displays the BMW iDrive header artwork supplied by the user, cropped to its banner area. */
    private static final class HeaderBrandView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Bitmap bitmap;
        private final Rect source = new Rect(16, 23, 590, 114);
        private final Rect destination = new Rect();
        private String trackTitle, trackArtist;
        private Bitmap trackArtwork;

        HeaderBrandView(Context context) {
            super(context);
            bitmap = BitmapFactory.decodeResource(context.getResources(), R.drawable.bmw_idrive_header_reference);
        }

        void setTrack(String title, String artist, Bitmap artwork) {
            trackTitle = title == null || title.trim().isEmpty() ? null : title;
            trackArtist = trackTitle == null ? null : artist;
            trackArtwork = trackTitle == null ? null : artwork;
            setContentDescription(title == null ? "BMW iDrive" : "Reproduciendo " + title
                    + (artist == null || artist.isEmpty() ? "" : " · " + artist));
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (trackTitle != null && !trackTitle.trim().isEmpty()) {
                float width = getWidth(), height = getHeight();
                paint.setShader(new android.graphics.LinearGradient(0, 0, width, height,
                        new int[]{Color.rgb(5, 20, 35), Color.rgb(2, 8, 15)}, null,
                        android.graphics.Shader.TileMode.CLAMP));
                canvas.drawRect(0, 0, width, height, paint);
                paint.setShader(null);
                paint.setColor(Color.rgb(40, 112, 164));
                paint.setStrokeWidth(Math.max(1f, height * .018f));
                canvas.drawLine(width * .03f, height * .91f, width * .97f, height * .91f, paint);
                paint.setColor(Color.rgb(242, 246, 250));
                if (trackArtwork != null && !trackArtwork.isRecycled()) {
                    paint.setColor(Color.WHITE);
                    RectF artRect = new RectF(6, 5, height - 6, height - 5);
                    canvas.drawBitmap(trackArtwork, null, artRect, paint);
                }
                paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
                float titleSize = Math.min(height * .36f, width * .065f);
                paint.setTextSize(titleSize);
                float textLeft = trackArtwork == null ? width * .05f : height + 8;
                float textWidth = width - textLeft - width * .04f;
                String title = fitText(trackTitle, textWidth, titleSize, paint);
                paint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(title, textLeft + textWidth / 2f, height * .52f, paint);
                if (trackArtist != null && !trackArtist.trim().isEmpty()) {
                    paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
                    paint.setTextSize(height * .19f);
                    canvas.drawText(fitText(trackArtist, textWidth, height * .19f, paint),
                            textLeft + textWidth / 2f, height * .77f, paint);
                }
                return;
            }
            destination.set(0, 0, getWidth(), getHeight());
            if (bitmap != null) canvas.drawBitmap(bitmap, source, destination, paint);
        }

        private static String fitText(String text, float maxWidth, float size, Paint paint) {
            String value = text == null ? "" : text.replace('\n', ' ').replace('\r', ' ').trim();
            paint.setTextSize(size);
            while (value.length() > 1 && paint.measureText(value) > maxWidth) {
                value = value.substring(0, value.length() - 2).trim() + "…";
            }
            return value;
        }
    }

    private enum StatusIconKind { VEHICLE, LIGHTS, BRAKE, SEATBELT, DOORS, REVERSE, MAINTENANCE, DIAGNOSTIC }

    /** Dashboard-style vehicle pictograms drawn locally, with no dependence on vendor assets. */
    private static final class StatusIconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final StatusIconKind kind;
        private final int color;

        StatusIconView(Context context, StatusIconKind kind, int color) {
            super(context);
            this.kind = kind;
            this.color = color;
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight(), s = Math.min(w, h);
            float cx = w / 2f, cy = h / 2f;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.7f, s * .055f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            if (kind == StatusIconKind.LIGHTS) drawLights(canvas, w, h);
            else if (kind == StatusIconKind.BRAKE) drawBrake(canvas, cx, cy, s);
            else if (kind == StatusIconKind.SEATBELT) drawSeatbelt(canvas, w, h);
            else if (kind == StatusIconKind.DOORS) drawDoors(canvas, w, h);
            else if (kind == StatusIconKind.REVERSE) drawReverse(canvas, cx, cy, s);
            else if (kind == StatusIconKind.MAINTENANCE) drawMaintenance(canvas, w, h);
            else if (kind == StatusIconKind.DIAGNOSTIC) drawDiagnostic(canvas, cx, cy, s);
            else drawVehicle(canvas, w, h);
        }

        private void drawLights(Canvas canvas, float w, float h) {
            RectF lamp = new RectF(w * .15f, h * .22f, w * .50f, h * .78f);
            canvas.drawArc(lamp, -90, 180, false, paint);
            canvas.drawLine(w * .33f, h * .22f, w * .33f, h * .78f, paint);
            for (int i = 0; i < 3; i++) {
                float y = h * (.31f + i * .19f);
                canvas.drawLine(w * .57f, y, w * .87f, y - h * .07f, paint);
            }
        }

        private void drawBrake(Canvas canvas, float cx, float cy, float s) {
            canvas.drawCircle(cx, cy, s * .29f, paint);
            canvas.drawArc(new RectF(cx - s * .46f, cy - s * .35f, cx - s * .08f, cy + s * .35f), 105, 150, false, paint);
            canvas.drawArc(new RectF(cx + s * .08f, cy - s * .35f, cx + s * .46f, cy + s * .35f), -75, 150, false, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(s * .40f);
            canvas.drawText("P", cx, cy + s * .145f, paint);
        }

        private void drawSeatbelt(Canvas canvas, float w, float h) {
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(w * .39f, h * .22f, Math.min(w, h) * .09f, paint);
            paint.setStyle(Paint.Style.STROKE);
            canvas.drawLine(w * .37f, h * .34f, w * .31f, h * .72f, paint);
            canvas.drawLine(w * .31f, h * .72f, w * .58f, h * .77f, paint);
            canvas.drawLine(w * .43f, h * .37f, w * .68f, h * .73f, paint);
            canvas.drawLine(w * .27f, h * .33f, w * .66f, h * .81f, paint);
        }

        private void drawDoors(Canvas canvas, float w, float h) {
            RectF body = new RectF(w * .34f, h * .14f, w * .66f, h * .86f);
            canvas.drawRoundRect(body, w * .10f, w * .10f, paint);
            canvas.drawLine(w * .37f, h * .40f, w * .18f, h * .28f, paint);
            canvas.drawLine(w * .37f, h * .59f, w * .18f, h * .72f, paint);
            canvas.drawLine(w * .63f, h * .40f, w * .82f, h * .28f, paint);
            canvas.drawLine(w * .63f, h * .59f, w * .82f, h * .72f, paint);
        }

        private void drawDiagnostic(Canvas canvas, float cx, float cy, float s) {
            paint.setStrokeWidth(Math.max(2f, s * .085f));
            canvas.drawLine(cx - s * .18f, cy + s * .18f, cx + s * .14f, cy - s * .14f, paint);
            canvas.drawCircle(cx - s * .24f, cy + s * .25f, s * .075f, paint);
            float jawX = cx + s * .20f;
            float jawY = cy - s * .20f;
            float radius = s * .18f;
            RectF jaw = new RectF(jawX - radius, jawY - radius, jawX + radius, jawY + radius);
            canvas.drawArc(jaw, 55f, 250f, false, paint);
            canvas.drawLine(jawX + s * .10f, jawY - s * .14f,
                    jawX + s * .25f, jawY - s * .25f, paint);
            canvas.drawLine(jawX + s * .14f, jawY + s * .10f,
                    jawX + s * .25f, jawY + s * .02f, paint);
        }

        private void drawReverse(Canvas canvas, float cx, float cy, float s) {
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(s * .58f);
            canvas.drawText("R", cx, cy + s * .20f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.5f, s * .05f));
            canvas.drawLine(cx + s * .20f, cy - s * .28f, cx + s * .43f, cy - s * .28f, paint);
            canvas.drawLine(cx + s * .43f, cy - s * .28f, cx + s * .34f, cy - s * .38f, paint);
            canvas.drawLine(cx + s * .43f, cy - s * .28f, cx + s * .34f, cy - s * .18f, paint);
        }

        private void drawMaintenance(Canvas canvas, float w, float h) {
            paint.setStrokeWidth(Math.max(1.6f, Math.min(w, h) * .055f));
            for (int i = 0; i < 3; i++) {
                float y = h * (.28f + i * .23f);
                canvas.drawCircle(w * .24f, y, Math.min(w, h) * .045f, paint);
                canvas.drawLine(w * .40f, y, w * .78f, y, paint);
            }
        }

        private void drawVehicle(Canvas canvas, float w, float h) {
            float s = Math.min(w, h);
            paint.setStrokeWidth(Math.max(1.6f, s * .055f));
            path.reset();
            path.moveTo(w * .24f, h * .48f);
            path.lineTo(w * .34f, h * .25f);
            path.quadTo(w * .50f, h * .17f, w * .66f, h * .25f);
            path.lineTo(w * .76f, h * .48f);
            canvas.drawPath(path, paint);
            canvas.drawRoundRect(new RectF(w * .18f, h * .43f, w * .82f, h * .76f),
                    s * .08f, s * .08f, paint);
            canvas.drawLine(w * .34f, h * .29f, w * .66f, h * .29f, paint);
            canvas.drawLine(w * .29f, h * .47f, w * .71f, h * .47f, paint);
            canvas.drawCircle(w * .31f, h * .57f, s * .045f, paint);
            canvas.drawCircle(w * .69f, h * .57f, s * .045f, paint);
            canvas.drawLine(w * .42f, h * .58f, w * .58f, h * .58f, paint);
            canvas.drawLine(w * .30f, h * .76f, w * .30f, h * .84f, paint);
            canvas.drawLine(w * .70f, h * .76f, w * .70f, h * .84f, paint);
        }
    }

    /** Local-map speed sign. A blank sign means no verified nearby maxspeed is cached. */
    private static final class SpeedLimitView extends View {
        private boolean aura;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF advisory = new RectF();
        private final int foreground, red, muted;
        private Integer limit;
        private boolean exact = true;

        SpeedLimitView(Context context, int foreground, int red, int muted) {
            super(context);
            this.foreground = foreground;
            this.red = red;
            this.muted = muted;
        }

        void setLimit(Integer limit) { setLimit(limit, true); }

        void setLimit(Integer limit, boolean exact) {
            this.limit = limit;
            this.exact = exact;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            // The number is the information drivers need first. Let both Spanish sign
            // variants use almost all their allotted area, while measuring the label so
            // 100/120 never clips on the fixed 1280x720 head unit.
            float size = Math.min(getWidth(), getHeight()) * (aura ? .80f : .96f);
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            // Draw the aura as filled concentric layers. Some aftermarket GPUs ignore blurred
            // shadows and very thin translucent strokes even though the emulator renders them.
            // These ordinary fills use the same hardware-safe primitives as the sign itself.
            if(aura && limit!=null) {
                int halo=exact?red:Color.rgb(25,126,235);
                paint.setStyle(Paint.Style.FILL);
                for(int i=10;i>=0;i--) {
                    float distance=i/10f;
                    float spread=size*(.014f+.066f*distance);
                    float strength=1f-distance;
                    paint.setColor(Color.argb(Math.round(10+72*strength*strength),
                            Color.red(halo),Color.green(halo),Color.blue(halo)));
                    if(exact) canvas.drawCircle(cx,cy,size*.495f+spread,paint);
                    else {
                        float half=size*.4625f+spread;
                        advisory.set(cx-half,cy-half,cx+half,cy+half);
                        canvas.drawRoundRect(advisory,size*.065f+spread,size*.065f+spread,paint);
                    }
                }
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(2f,size*.012f));
                paint.setColor(Color.argb(185,Color.red(halo),Color.green(halo),Color.blue(halo)));
                if(exact) canvas.drawCircle(cx,cy,size*.505f,paint);
                else {
                    float half=size*.4725f;
                    advisory.set(cx-half,cy-half,cx+half,cy+half);
                    canvas.drawRoundRect(advisory,size*.075f,size*.075f,paint);
                }
            }
            String label = limit == null ? "—" : String.valueOf(limit);
            float textWidthLimit;
            if (limit != null && !exact) {
                float side = size * .90f;
                advisory.set(cx - side / 2f, cy - side / 2f,
                        cx + side / 2f, cy + side / 2f);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.rgb(21, 94, 220));
                canvas.drawRoundRect(advisory, size * .065f, size * .065f, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(2f, size * .025f));
                paint.setColor(Color.WHITE);
                canvas.drawRoundRect(advisory, size * .065f, size * .065f, paint);
                textWidthLimit = side * .78f;
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.WHITE);
                canvas.drawCircle(cx, cy, size * .47f, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(3f, size * .085f));
                paint.setColor(red);
                canvas.drawCircle(cx, cy, size * .45f, paint);
                // The usable horizontal chord is deliberately smaller than the outer
                // radius so the value cannot touch the legal-limit red ring.
                textWidthLimit = size * .58f;
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            float textSize = size * .66f;
            paint.setTextSize(textSize);
            float measured = Math.max(1f, paint.measureText(label));
            if (measured > textWidthLimit) {
                textSize *= textWidthLimit / measured;
                paint.setTextSize(textSize);
            }
            paint.setColor(limit == null ? muted : exact ? Color.rgb(18, 23, 29) : Color.WHITE);
            canvas.drawText(label, cx,
                    cy - (paint.ascent() + paint.descent()) / 2f, paint);
            paint.setTypeface(Typeface.DEFAULT);
        }
    }

    /**
     * INVIVE is a DGT surveillance-zone inventory, never a radar or a statutory speed sign.
     * Orange means the trajectory reaches the entry; red means the current fix is inside.
     */
    private static final class InviveNoticeView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final RectF iconBounds = new RectF();
        private final RectF eyeBounds = new RectF();
        private final Bitmap watchEye;
        private final int foreground, muted;
        private static final int APPROACH_ORANGE = Color.rgb(247, 147, 31);
        private static final int ACTIVE_RED = Color.rgb(222, 48, 48);
        private InviveRepository.Alert alert;

        InviveNoticeView(Context context, int foreground, int blue, int muted, int accent) {
            super(context);
            this.foreground = foreground;
            this.muted = muted;
            this.watchEye = BitmapFactory.decodeResource(getResources(), R.drawable.invive_watch_eye_horizontal);
            setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        }

        void setAlert(InviveRepository.Alert alert) {
            this.alert = alert;
            setContentDescription(alert == null ? "Sin zona INVIVE próxima"
                    : (alert.inside ? "Dentro de zona de vigilancia INVIVE en "
                    : "Aproximándose a zona de vigilancia INVIVE en ") + alert.road);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (alert == null) return;
            float w = getWidth();
            float h = getHeight();
            int stateColor = alert.inside ? ACTIVE_RED : APPROACH_ORANGE;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(4, 18, 32));
            rect.set(3, 3, w - 3, h - 3);
            canvas.drawRoundRect(rect, dp(10), dp(10), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f);
            paint.setColor(stateColor);
            canvas.drawRoundRect(rect, dp(10), dp(10), paint);

            float iconSize = Math.min(h * .75f, w * .20f);
            iconBounds.set(dp(10), (h - iconSize) / 2f,
                    dp(10) + iconSize, (h + iconSize) / 2f);
            // The eye itself stays neutral and horizontal. The coloured tile is the state cue:
            // orange before the entry and red only once the confirmed trajectory is inside.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(stateColor);
            canvas.drawRoundRect(iconBounds, dp(10), dp(10), paint);
            float iconInset = Math.max(dp(7), iconSize * .12f);
            eyeBounds.set(iconBounds.left + iconInset, iconBounds.top + iconInset,
                    iconBounds.right - iconInset, iconBounds.bottom - iconInset);
            paint.setFilterBitmap(true);
            canvas.drawBitmap(watchEye, null, eyeBounds, paint);

            float left = iconBounds.right + dp(12);
            float right = w - dp(10);
            drawFittedText(canvas, "ZONA DE VIGILANCIA", left, h * .25f, right,
                    Math.max(12f, h * .16f), Math.max(9f, h * .11f), stateColor,
                    Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            drawFittedText(canvas,
                    alert.road == null || alert.road.isEmpty() ? "Vía DGT" : alert.road,
                    left, h * .43f, right, Math.max(10f, h * .13f), Math.max(8f, h * .09f),
                    foreground, Typeface.DEFAULT);
            String distance = Double.isFinite(alert.distanceMeters)
                    ? (alert.inside ? "Salida a " : "Entrada a ") + formatDistance(alert.distanceMeters)
                    : (alert.inside ? "TRAMO ACTIVO" : "ENTRADA PRÓXIMA");
            drawFittedText(canvas, distance, left, h * .72f, right,
                    Math.max(19f, h * .27f), Math.max(14f, h * .18f), foreground,
                    Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            drawFittedText(canvas, alert.inside ? "INVIVE DGT · EN TRAMO · NO ES RADAR"
                    : "INVIVE DGT · APROXIMACIÓN · NO ES RADAR", left, h * .91f, right,
                    Math.max(9f, h * .105f), Math.max(7f, h * .075f), muted, Typeface.DEFAULT);
        }

        private void drawFittedText(Canvas canvas, String value, float left, float baseline,
                                    float right, float requestedSize, float minimumSize, int color,
                                    Typeface typeface) {
            String text = value == null ? "" : value.trim();
            if (text.isEmpty() || right <= left) return;
            float available = right - left;
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setTypeface(typeface);
            float textSize = Math.max(minimumSize, requestedSize);
            paint.setTextSize(textSize);
            float measured = paint.measureText(text);
            if (measured > available && measured > 0f) {
                textSize = Math.max(minimumSize, textSize * available / measured);
                paint.setTextSize(textSize);
            }
            if (paint.measureText(text) > available) {
                String ellipsis = "…";
                String fitted = ellipsis;
                for (int end = text.length() - 1; end > 0; end--) {
                    String candidate = text.substring(0, end).trim() + ellipsis;
                    if (paint.measureText(candidate) <= available) {
                        fitted = candidate;
                        break;
                    }
                }
                text = fitted;
            }
            paint.setColor(color);
            canvas.drawText(text, left, baseline, paint);
        }

        private static String formatDistance(double meters) {
            return meters >= 1_000d ? String.format(Locale.getDefault(), "%.1f km", meters / 1_000d)
                    : String.format(Locale.getDefault(), "%.0f m", meters);
        }

        private int dp(int value) {
            return Math.round(value * getResources().getDisplayMetrics().density);
        }
    }

    /** Compact local warning for an approaching DGT fixed/section camera. No mobile controls exist here. */
    private static final class RadarNoticeView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final RectF signBounds = new RectF();
        private final int foreground, blue, muted;
        private final Bitmap officialRadarSign;
        private RadarRepository.Alert alert;
        private Integer roadLimit;

        RadarNoticeView(Context context, int foreground, int blue, int muted) {
            super(context);
            this.foreground = foreground;
            this.blue = blue;
            this.muted = muted;
            this.officialRadarSign = BitmapFactory.decodeResource(getResources(), R.drawable.radar_sign_es);
        }

        void setAlert(RadarRepository.Alert alert, Integer roadLimit) {
            this.alert = alert;
            this.roadLimit = roadLimit;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (alert == null) return;
            float w = getWidth(), h = getHeight();
            // Slow 0.5 Hz breathing glow: it never flashes to black or changes the card content,
            // and therefore avoids a high-frequency/stroboscopic warning while remaining visible.
            double phase = (android.os.SystemClock.uptimeMillis() % 2_000L) / 2_000d;
            float pulse = (float) ((1d - Math.cos(phase * Math.PI * 2d)) * .5d);
            rect.set(dp(5), dp(5), w - dp(5), h - dp(5));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(9));
            paint.setColor(Color.argb(Math.round(28 + 56 * pulse), 238, 32, 36));
            canvas.drawRoundRect(rect, dp(10), dp(10), paint);
            paint.setStrokeWidth(dp(4));
            paint.setColor(Color.argb(Math.round(60 + 85 * pulse), 255, 55, 45));
            canvas.drawRoundRect(rect, dp(9), dp(9), paint);
            rect.set(dp(3), dp(3), w - dp(3), h - dp(3));
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(5, 22, 39));
            canvas.drawRoundRect(rect, dp(8), dp(8), paint);
            // Overlay a translucent red halo on the card edge; the crisp blue frame below stays
            // readable while the red intensity breathes slowly around it.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(7));
            paint.setColor(Color.argb(Math.round(52 + 96 * pulse), 255, 35, 40));
            canvas.drawRoundRect(rect, dp(8), dp(8), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.2f, h * .018f));
            paint.setColor(Color.rgb(38, 93, 143));
            canvas.drawRoundRect(rect, dp(8), dp(8), paint);

            // Use the supplied Spanish radar road-sign image verbatim. Scaling preserves
            // the bitmap's proportions; no custom redraw or third-party icon is involved.
            float signHeight = Math.min(h * .90f, w * .28f / ((float) officialRadarSign.getWidth() / officialRadarSign.getHeight()));
            float signWidth = signHeight * officialRadarSign.getWidth() / officialRadarSign.getHeight();
            signBounds.set(dp(8), (h - signHeight) / 2f, dp(8) + signWidth,
                    (h + signHeight) / 2f);
            paint.setFilterBitmap(true);
            canvas.drawBitmap(officialRadarSign, null, signBounds, paint);

            float textLeft = signBounds.right + dp(12);
            paint.setStyle(Paint.Style.FILL);
            paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setTextSize(Math.max(10f, h * .15f));
            paint.setColor(Color.rgb(246, 163, 33));
            canvas.drawText("TRAMO".equals(alert.type) ? "RADAR DE TRAMO" : "RADAR FIJO", textLeft, h * .20f, paint);
            paint.setTypeface(Typeface.DEFAULT);
            paint.setTextSize(Math.max(8f, h * .12f));
            paint.setColor(foreground);
            String road = alert.road == null || alert.road.isEmpty() ? "Vía DGT" : alert.road;
            canvas.drawText(road, textLeft, h * .37f, paint);
            String distance = formatDistance(alert.distanceMeters);
            float distanceSize = Math.max(21f, h * .29f);
            paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            paint.setTextSize(distanceSize);
            float available = Math.max(40f, w * .61f - textLeft);
            if (paint.measureText(distance) > available) paint.setTextSize(distanceSize * available / paint.measureText(distance));
            paint.setColor(foreground);
            canvas.drawText(distance, textLeft, h * .67f, paint);
            paint.setTypeface(Typeface.DEFAULT);
            paint.setTextSize(Math.max(8f, h * .115f));
            paint.setColor(alert.approaching ? Color.rgb(91, 213, 144) : muted);
            String direction = alert.trajectoryConfirmed ? "↓ TRAYECTORIA CONFIRMADA" : "RADAR CERCANO";
            canvas.drawText(direction, textLeft, h * .90f, paint);

            float sign = Math.min(h * .77f, w * .24f);
            float cx = w - sign * .63f, signCy = h * .50f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(cx, signCy, sign * .47f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2.5f, sign * .095f));
            paint.setColor(Color.rgb(218, 33, 35));
            canvas.drawCircle(cx, signCy, sign * .43f, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            paint.setTextSize(sign * .16f);
            paint.setColor(muted);
            canvas.drawText("VÍA", cx, signCy - sign * .56f, paint);
            paint.setTextSize(sign * (roadLimit == null ? .36f : roadLimit >= 100 ? .31f : .36f));
            paint.setColor(roadLimit == null ? Color.rgb(80, 88, 96) : Color.rgb(20, 22, 26));
            canvas.drawText(roadLimit == null ? "—" : String.valueOf(roadLimit), cx,
                    signCy - (paint.ascent() + paint.descent()) / 2f, paint);
            paint.setTypeface(Typeface.DEFAULT);
            if (getWindowVisibility() == VISIBLE && isShown()) postInvalidateDelayed(33L);
        }

        private static String formatDistance(double meters) {
            return meters >= 1_000d ? String.format(Locale.getDefault(), "%.1f km", meters / 1_000d)
                    : String.format(Locale.getDefault(), "%.0f m", meters);
        }

        private int dp(int value) {
            return Math.round(value * getResources().getDisplayMetrics().density);
        }
    }

    /** Gauge draws the repository-selected GPS speed; raw CAN is never promoted to the dial. */
    private static final class SpeedGaugeView extends View {
        private static final double GREEN_LIMIT_KMH = 120d;
        private static final double GAUGE_MAX_KMH = 260d;
        private static final int SPEED_GREEN = Color.rgb(72, 196, 118);
        private static final int SPEED_ORANGE = Color.rgb(246, 126, 13);
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arc = new RectF();
        private Double speed;
        private String gear;
        private Integer roadLimit;

        SpeedGaugeView(Context context) { super(context); }

        void setSpeed(Double speed) { this.speed = speed; invalidate(); }

        void setGear(String gear) { this.gear = gear; invalidate(); }

        void setRoadLimit(Integer roadLimit) {
            this.roadLimit = roadLimit != null && roadLimit > 0 && roadLimit <= GAUGE_MAX_KMH
                    ? roadLimit : null;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float width = getWidth();
            float height = getHeight();
            float gaugeHeight = height;
            float size = Math.min(width, gaugeHeight) * .91f;
            float left = (width - size) / 2f;
            float top = Math.max(0f, (gaugeHeight - size) / 2f);
            float centerX = width / 2f;
            float centerY = top + size / 2f;
            arc.set(left, top, left + size, top + size);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2f, size * .012f));
            paint.setColor(Color.rgb(26, 68, 112));
            canvas.drawArc(arc, 135, 270, false, paint);
            arc.inset(size * .035f, size * .035f);
            paint.setStrokeWidth(Math.max(1f, size * .006f));
            paint.setColor(Color.rgb(126, 157, 187));
            canvas.drawArc(arc, 205, 130, false, paint);
            arc.inset(-size * .035f, -size * .035f);
            Double displaySpeed = speed != null && Double.isFinite(speed) ? Math.max(0d, speed) : null;
            // Without a verified map limit the dial stays green. Orange is reserved for a
            // confirmed local limit that the current GPS speed has exceeded.
            double colourLimit = roadLimit == null ? Double.POSITIVE_INFINITY : roadLimit;
            if (displaySpeed != null && displaySpeed > 0d) {
                double clamped = Math.min(displaySpeed, GAUGE_MAX_KMH);
                float greenSweep = (float) (270d * Math.min(clamped, colourLimit) / GAUGE_MAX_KMH);
                // The E87 dial fills only along its outer ring: no pie/triangle obscures the centre.
                // Tick marks and the real 0–260 km/h scale are drawn afterwards.
                paint.setStrokeWidth(Math.max(3f, size * .020f));
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setAlpha(58);
                paint.setColor(SPEED_GREEN);
                canvas.drawArc(arc, 135, greenSweep, false, paint);
                if (clamped > colourLimit) {
                    float orangeSweep = (float) (270d * (clamped - colourLimit) / GAUGE_MAX_KMH);
                    paint.setColor(SPEED_ORANGE);
                    canvas.drawArc(arc, 135 + greenSweep, orangeSweep, false, paint);
                }
                paint.setAlpha(255);
                paint.setStrokeWidth(Math.max(1.5f, size * .010f));
                paint.setColor(SPEED_GREEN);
                canvas.drawArc(arc, 135, greenSweep, false, paint);
                if (clamped > colourLimit) {
                    float orangeSweep = (float) (270d * (clamped - colourLimit) / GAUGE_MAX_KMH);
                    paint.setColor(SPEED_ORANGE);
                    canvas.drawArc(arc, 135 + greenSweep, orangeSweep, false, paint);
                }
                paint.setStrokeCap(Paint.Cap.BUTT);
            }
            for (int kmh = 0; kmh <= 260; kmh += 10) {
                double radians = Math.toRadians(135 + 270d * kmh / GAUGE_MAX_KMH);
                float outer = size * .49f;
                boolean major = kmh % 20 == 0;
                float inner = outer - (major ? size * .065f : size * .032f);
                float x1 = centerX + (float) Math.cos(radians) * outer;
                float y1 = centerY + (float) Math.sin(radians) * outer;
                float x2 = centerX + (float) Math.cos(radians) * inner;
                float y2 = centerY + (float) Math.sin(radians) * inner;
                paint.setStrokeWidth(major ? Math.max(2f, size * .011f) : Math.max(1f, size * .005f));
                paint.setColor(Color.rgb(186, 215, 239));
                canvas.drawLine(x1, y1, x2, y2, paint);
            }
            if (roadLimit != null) {
                double radians = Math.toRadians(135 + 270d * roadLimit / GAUGE_MAX_KMH);
                float outer = size * .515f;
                float inner = outer - size * .105f;
                float x1 = centerX + (float) Math.cos(radians) * outer;
                float y1 = centerY + (float) Math.sin(radians) * outer;
                float x2 = centerX + (float) Math.cos(radians) * inner;
                float y2 = centerY + (float) Math.sin(radians) * inner;
                paint.setStrokeWidth(Math.max(3f, size * .017f));
                paint.setColor(SPEED_ORANGE);
                canvas.drawLine(x1, y1, x2, y2, paint);
            }
            String value = displaySpeed == null ? "—" : String.format(Locale.getDefault(), "%.0f", displaySpeed);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.NORMAL));
            paint.setTextSize(size * .29f);
            paint.setColor(displaySpeed == null ? Color.rgb(243, 246, 249)
                    : displaySpeed > colourLimit ? SPEED_ORANGE : SPEED_GREEN);
            canvas.drawText(value, centerX, centerY + size * .015f, paint);
            paint.setTextSize(size * .10f);
            paint.setColor(Color.rgb(154, 170, 186));
            canvas.drawText("km/h", centerX, centerY + size * .15f, paint);
            String activeGear = gear == null ? "" : gear.trim();
            if (!activeGear.isEmpty()) {
                paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
                paint.setTextSize(size * .20f);
                paint.setColor("R".equals(activeGear) ? SPEED_ORANGE
                        : Color.rgb(124, 180, 239));
                canvas.drawText(activeGear, centerX, centerY + size * .39f, paint);
                paint.setTypeface(Typeface.DEFAULT);
            }
            paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(Math.max(8f, size * .055f));
            paint.setColor(Color.rgb(218, 230, 240));
            for (int scaleSpeed = 0; scaleSpeed <= 260; scaleSpeed += 20) {
                double radians = Math.toRadians(135 + 270d * scaleSpeed / GAUGE_MAX_KMH);
                float labelRadius = size * .385f;
                float x = centerX + (float) Math.cos(radians) * labelRadius;
                float y = centerY + (float) Math.sin(radians) * labelRadius
                        - (paint.ascent() + paint.descent()) / 2f;
                if (roadLimit != null && scaleSpeed == roadLimit) paint.setColor(SPEED_ORANGE);
                canvas.drawText(String.valueOf(scaleSpeed), x, y, paint);
                paint.setColor(Color.rgb(218, 230, 240));
            }
            if (roadLimit != null && roadLimit % 20 != 0) {
                double radians = Math.toRadians(135 + 270d * roadLimit / GAUGE_MAX_KMH);
                float labelRadius = size * .345f;
                float x = centerX + (float) Math.cos(radians) * labelRadius;
                float y = centerY + (float) Math.sin(radians) * labelRadius
                        - (paint.ascent() + paint.descent()) / 2f;
                paint.setColor(SPEED_ORANGE);
                canvas.drawText(String.valueOf(roadLimit), x, y, paint);
            }
            paint.setTypeface(Typeface.DEFAULT);
        }
    }

}
