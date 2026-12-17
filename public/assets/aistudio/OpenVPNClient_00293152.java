package com.technore.tunnel.activities;

import static android.Manifest.permission.POST_NOTIFICATIONS;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog.Builder;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.net.VpnService;
import android.os.Bundle;
import android.os.Handler;
import android.preference.PreferenceManager;
import android.view.WindowManager;
import android.text.method.PasswordTransformationMethod;
import android.text.method.SingleLineTransformationMethod;
import android.util.Log;
import android.view.ContextMenu;
import android.view.ContextMenu.ContextMenuInfo;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.View.OnTouchListener;
import android.widget.AdapterView;
import android.widget.AdapterView.OnItemSelectedListener;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.TextView.OnEditorActionListener;
import com.technore.tunnel.service.OpenVPNService.*;
import android.view.LayoutInflater;
import android.widget.*;
import java.io.*;
import com.technore.tunnel.core.*;
import org.json.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.*;
import com.technore.tunnel.adapter.Adapter;
import com.technore.tunnel.adapter.Adapter.*;
import com.technore.tunnel.service.*;
import com.technore.tunnel.service.vpn.TunnelManagerHelper;
import com.technore.tunnel.service.vpn.logger.ConnectionStatus;
import com.technore.tunnel.service.vpn.logger.SkStatus;
import com.technore.tunnel.thread.DNSTunnelThread;
import com.technore.tunnel.utils.*;
import com.technore.tunnel.json.JsonManager.*;
import android.content.*;
import net.openvpn.openvpn.*;
import android.*;
import com.github.angads25.filepicker.model.*;
import com.github.angads25.filepicker.view.*;
import com.github.angads25.filepicker.controller.*;
import android.content.pm.*;
import devabir.dxvipvpn.R;
import android.os.*;
import java.net.*;
import android.app.ActivityManager;
import com.technore.tunnel.*;
import com.technore.tunnel.view.*;
import android.net.*;
import com.android.volley.toolbox.*;
import com.android.volley.*;
import android.graphics.*;
import me.wangyuwei.flipshare.*;
import com.technore.tunnel.view.CircleProgressBar;
import com.google.android.material.bottomsheet.*;
import androidx.core.content.*;
import androidx.core.app.*;
import com.google.android.material.bottomnavigation.*;
import androidx.appcompat.app.*;
import androidx.appcompat.widget.Toolbar;
import com.technore.tunnel.helper.*;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.OnBackPressedDispatcher;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.drawerlayout.widget.*;
import android.widget.AdapterView.*;
import com.technore.tunnel.adapter.NetworkSpinnerAdapter;
import devabir.dxvipvpn.BuildConfig;
import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;
import com.google.android.gms.ads.rewarded.RewardItem;
import com.google.android.gms.ads.rewardedinterstitial.RewardedInterstitialAd;
import com.google.android.gms.ads.rewardedinterstitial.RewardedInterstitialAdLoadCallback;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;
import com.google.android.gms.ads.OnUserEarnedRewardListener;
import com.google.android.gms.ads.rewarded.RewardItem;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.AdListener;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.rewardedinterstitial.RewardedInterstitialAd;
import com.google.android.gms.ads.rewardedinterstitial.RewardedInterstitialAdLoadCallback;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.initialization.InitializationStatus;
import com.google.android.gms.ads.initialization.OnInitializationCompleteListener;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.RequestConfiguration;
import com.google.android.gms.ads.initialization.InitializationStatus;
import com.google.android.gms.ads.initialization.OnInitializationCompleteListener;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import android.content.Context;
import android.app.Activity;
import android.app.ActivityManager;
import java.util.concurrent.atomic.AtomicBoolean;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.FormError;
import com.google.android.ump.UserMessagingPlatform;
import com.google.android.ump.ConsentForm;
import com.google.android.ump.ConsentDebugSettings;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.snackbar.Snackbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.database.DataSetObserver;
import android.widget.FrameLayout;
import com.google.android.gms.ads.AdSize;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import static dev.dev7.lib.v2ray.utils.V2rayConstants.SERVICE_CONNECTION_STATE_BROADCAST_EXTRA;
import static dev.dev7.lib.v2ray.utils.V2rayConstants.SERVICE_DOWNLOAD_SPEED_BROADCAST_EXTRA;
import static dev.dev7.lib.v2ray.utils.V2rayConstants.SERVICE_DOWNLOAD_TRAFFIC_BROADCAST_EXTRA;
import static dev.dev7.lib.v2ray.utils.V2rayConstants.SERVICE_DURATION_BROADCAST_EXTRA;
import static dev.dev7.lib.v2ray.utils.V2rayConstants.SERVICE_UPLOAD_SPEED_BROADCAST_EXTRA;
import static dev.dev7.lib.v2ray.utils.V2rayConstants.SERVICE_UPLOAD_TRAFFIC_BROADCAST_EXTRA;
import static dev.dev7.lib.v2ray.utils.V2rayConstants.V2RAY_SERVICE_STATICS_BROADCAST_INTENT;
import dev.dev7.lib.v2ray.V2rayController;
import dev.dev7.lib.v2ray.utils.V2rayConfigs;
import dev.dev7.lib.v2ray.utils.V2rayConstants;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;
import com.google.android.gms.ads.rewarded.ServerSideVerificationOptions;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import android.app.ProgressDialog;


public class OpenVPNClient extends OpenVPNClientBase implements ServerUpdate.OnUpdateListener,OnClickListener, OnTouchListener, OnItemSelectedListener, OnEditorActionListener,ExpireDate.ExpireDateListener, PayloadGenerator.GeneratorListener,
RadioGroup.OnCheckedChangeListener, BottomNavigationView.OnNavigationItemSelectedListener,GeneratorHelper.GeneratorListener,DNSTunnelThread.SocksListener, SkStatus.StateListener,SocksDNSService.TunListener
{
    private static final int REQUEST_IMPORT_PKCS12 = 3;
    private static final int REQUEST_IMPORT_PROFILE = 2;
    private static final int REQUEST_VPN_ACTOR_RIGHTS = 1;
    private static final boolean RETAIN_AUTH = false;
    private static final int S_BIND_CALLED = 1;
    private static final int S_ONSTART_CALLED = 2;
    private static final String TAG = "OpenVPNClient";
    private static final int UIF_PROFILE_SETTING_FROM_SPINNER = 262144;
    private static final int UIF_REFLECTED = 131072;
    private static final int UIF_RESET = 65536;
    private static final boolean UI_OVERLOADED = false;
    private String autostart_profile_name;
    private View button_group;
    private TextView bytes_in_view;
    private TextView bytes_out_view;
    private TextView challenge_view;
    private View conn_details_group;
    private Button connect_button;
    private Button disconnect_button;
    private View cr_group;
    private FinishOnConnect delayed_finish_on_connect = FinishOnConnect.DISABLED;
    private TextView details_more_less;
    
    private TextView duration_view;
    private FinishOnConnect finish_on_connect = FinishOnConnect.DISABLED;
    private View info_group;
    private boolean last_active = RETAIN_AUTH;
    private TextView last_pkt_recv_view;
    private ScrollView main_scroll_view;
    private EditText password_edit;
    private View password_group;
    private CheckBox password_save_checkbox;
    private EditText pk_password_edit;
    private View pk_password_group;
    private CheckBox pk_password_save_checkbox;
    private View post_import_help_blurb;
    private PrefUtil prefs;
    private ImageButton profile_edit;
    private View profile_group;
    private Spinner profile_spin;
    private ProgressBar progress_bar;
    private ImageButton proxy_edit;
    private View proxy_group;
    private Spinner proxy_spin;
    private PasswordUtil pwds;
    private EditText response_edit;
    private View server_group;
    private Spinner server_spin;
    private int startup_state = 0;
    private View stats_expansion_group;
    private View stats_group;
    private Handler stats_timer_handler = new Handler();
    private Runnable stats_timer_task = new Runnable() {
        public void run() {
            OpenVPNClient.this.show_stats();
            OpenVPNClient.this.schedule_stats();
        }
    };
    private ImageView status_icon_view;
    private TextView status_view;
    private boolean stop_service_on_client_exit = RETAIN_AUTH;
    private View[] textgroups;
    private TextView[] textviews;
    private Handler ui_reset_timer_handler = new Handler();
    private Runnable ui_reset_timer_task = new Runnable() {
        public void run() {
            if (!OpenVPNClient.this.is_active()) {
                OpenVPNClient.this.ui_setup(OpenVPNClient.RETAIN_AUTH, OpenVPNClient.UIF_RESET, null);
            }
        }
    };
    private EditText username_edit;
    private View username_group;
    private ConfigUtil config;
    private boolean showNoUpdate;

    private EditText myuser,mypass;
    

    private TextView mServerVersion;
    public NetworkSpinnerAdapter networkAdapter;
    private BottomSheetDialog mBottomSheetDialog;

    private TextView mExpirationDate;

    private View mNetworkLayout;
    ArrayList<JSONObject> listNetwork = new ArrayList<>();
    public Adapter.ServerAdapter mServerAdapter;
    private ServerSelectDialog mServerDialog;

    public ArrayList<JSONObject> listProfiles;
    private Timer timer;
    private EditText mCustomTweakEdit;

    private boolean autoUpdate;

    private Spinner network_spin;
    private CircleProgressBar progress;
    private static final int VPN_REQUEST_CODE = 100;
    private BroadcastReceiver v2rayBroadCastReceiver;
    private AdView adView;
    private InterstitialAd mInterstitialAd;
    private FrameLayout adContainerView;
    private ConsentInformation consentInformation;
    private final AtomicBoolean isMobileAdsInitializeCalled = new AtomicBoolean(false);
    private boolean adIsLoading;
    private ProgressDialog progressDialog;
    private AlertDialog mDialog;
    private ProgressDialog pd;
    public static boolean isAdShow = false;
    private boolean mTimerEnabled;
    private boolean mTimerRunning;
    private long mTimeLeftInMillis;
    private long mEndTime;
	private Button mButtonSet;
	private CountDownTimer mBtnCountDown;
    private CountDownTimer mBtnCountDown2;
	private long mTimeLeftBtn;
    private long mTimeLeftBtn2;
	private long mStartTimeInMillis;
    private RewardedAd rewardedAd;
	public static boolean mConnected;
	public static boolean mShown;
	
	private void setupRewardedAd(){
        if (OpenVPNClient.this.rewardedAd == null && !isWaitingTimeRunning) {
            AdRequest adRequest = new AdRequest.Builder().build();
            pd = new ProgressDialog(OpenVPNClient.this);
            pd.setMessage("Requesting Ad Please wait...");
            pd.setCancelable(true);
            if (isAdShow)pd.show();
            if (!isAdShow)if (pd.isShowing())pd.dismiss();
            RewardedAd.load(OpenVPNClient.this, BuildConfig.REWARDEDID,adRequest, new RewardedAdLoadCallback() {
                @Override
                public void onAdFailedToLoad(@NonNull LoadAdError loadAdError) {
                    OpenVPNClient.this.rewardedAd = null;
                    if (pd.isShowing())pd.dismiss();
                    ((Button)findViewById(R.id.adsReady)).setText("Failed to Load Ads");
                }
                @Override
                public void onAdLoaded(@NonNull RewardedAd ad) {
                    OpenVPNClient.this.rewardedAd = ad;
                    ServerSideVerificationOptions options = new ServerSideVerificationOptions.Builder().setCustomData("SAMPLE_CUSTOM_DATA_STRING").build();
                    OpenVPNClient.this.rewardedAd.setServerSideVerificationOptions(options);
                    if (pd.isShowing())pd.dismiss();
                    OpenVPNClient.this.rewardedAd.setFullScreenContentCallback(new FullScreenContentCallback() {
                        @Override
                        public void onAdClicked() {
                            // Called when a click is recorded for an ad.
                        }
                        @Override
                        public void onAdDismissedFullScreenContent() {
                            OpenVPNClient.this.rewardedAd = null;
                            TIMER_SECOND_LEFT = getCount();
                            
                            startWaitingTimer();
                        }
                        @Override
                        public void onAdFailedToShowFullScreenContent(AdError adError) {
                            OpenVPNClient.this.rewardedAd = null;
                            //showToast("");
                            ((Button)findViewById(R.id.adsReady)).setText("Failed to Load Ads");
                        }
                        @Override
                        public void onAdImpression() {
                            // Called when an impression is recorded for an ad.
                        }
                        @Override
                        public void onAdShowedFullScreenContent() {
                            isAdShow = false;
                            
                        }
                    });
                    if (pd.isShowing())pd.dismiss();
                    showRewardedAd();
                }
            });
        }
    }
    private void showRewardedAd(){
        if (OpenVPNClient.this.rewardedAd != null && isAdShow) {
            Activity activityContext = OpenVPNClient.this;
            OpenVPNClient.this.rewardedAd.show(activityContext, rewardItem -> {
                long currenTime1 = 7200;
                long currenTime2 = getCount()+currenTime1;
                addCount(currenTime2);
                isAdShow = false;
                showToast("+2 Hours added successfully!");
            });
        }
    }
    
    private CountDownTimer mCountDownTimer = null;
    private String TIMER_COUNTDOWN_LEFT = "_TIMER_COUNTDOWN_LEFT";
    private String COIN_TIME_PREF = "_COIN_TIME_PREF";
    private long TIMER_SECOND_LEFT;
    private void startCountDownTimer() {
        if(mCountDownTimer!=null){
            mCountDownTimer.cancel();
            mCountDownTimer=null;
        }
        TIMER_SECOND_LEFT = getCount();
        if (mCountDownTimer==null){
            mCountDownTimer = new CountDownTimer(TIMER_SECOND_LEFT * 1000 + 100, 1000) {
                @Override
                public void onTick(long millisUntilFinished) {
                    TIMER_SECOND_LEFT = millisUntilFinished / 1000;
                    geCountDownTimer(TIMER_SECOND_LEFT);
                    addCount(TIMER_SECOND_LEFT);
                }
                @Override
                public void onFinish() {
                    TIMER_SECOND_LEFT=0;
                    stopVPN();
                    //stopTunnelService();
                }
            }.start();
        }
    }
    private void stopCountDownTimer(){
        new Thread(() -> {
            if(mCountDownTimer!=null){
                mCountDownTimer.cancel();
                mCountDownTimer=null;
            }
        }).start();
    }

    private void addCount(long _data) {
        SharedPreferences sharedPref = getSharedPreferences(COIN_TIME_PREF, Context.MODE_PRIVATE);
        SharedPreferences.Editor coins_edit = sharedPref.edit();
        JSONObject js = new JSONObject();
        try {
            js.put("dataIn", _data);
            coins_edit.putString(TIMER_COUNTDOWN_LEFT,js.toString(1));
            coins_edit.apply();
        } catch (Exception ignored) {
        }
    }

    private long getCount() {
        SharedPreferences sharedPref = getSharedPreferences(COIN_TIME_PREF, Context.MODE_PRIVATE);
        try {
            JSONObject js = new JSONObject(sharedPref.getString(TIMER_COUNTDOWN_LEFT, "{}"));
            if (js.length()!=0){
                return js.getLong("dataIn");
            }
            return 3600;
        } catch (Exception x) {
            return 3600;
        }
    }
    private boolean isWaitingTimeRunning = false;
    private CountDownTimer mWaitingTimer = null;
    private void startWaitingTimer() {
        if(mWaitingTimer!=null){
            mWaitingTimer.cancel();
            mWaitingTimer=null;
        }
        mWaitingTimer = new CountDownTimer(32000, 1000) {
            @Override
            public void onTick(long millisUntilFinished) {
                isWaitingTimeRunning = true;
                ((Button)findViewById(R.id.adsReady)).setText("ADS NOT READY");
            }
            @Override
            public void onFinish() {
                isWaitingTimeRunning = false;
                ((Button)findViewById(R.id.adsReady)).setText("LOAD ADS");
            }
        }.start();
    }

    private void geCountDownTimer(long secondsLeft){
        long dₐyₚᵣ = TimeUnit.SECONDS.toDays(secondsLeft);
        long ₕₒᵤᵣₛₚᵣ = TimeUnit.SECONDS.toHours(secondsLeft) - (dₐyₚᵣ * 24);
        long ₘᵢₙᵤₜₑₚᵣ = TimeUnit.SECONDS.toMinutes(secondsLeft) - (TimeUnit.SECONDS.toHours(secondsLeft)* 60);
        long ₛₑcₒₙdₛᵥ = TimeUnit.SECONDS.toSeconds(secondsLeft -TimeUnit.SECONDS.toMinutes(secondsLeft)* 60);
        ((TextView)findViewById(R.id.adsCardTimerTv)).setText(String.valueOf(dₐyₚᵣ) + "d:" + String.valueOf(ₕₒᵤᵣₛₚᵣ) + "h:" + String.valueOf(ₘᵢₙᵤₜₑₚᵣ) + "m:" + String.valueOf(ₛₑcₒₙdₛᵥ) + "s");
        //showNotify(String.valueOf(dₐyₚᵣ) + "d:" + String.valueOf(ₕₒᵤᵣₛₚᵣ) + "h:" + String.valueOf(ₘᵢₙᵤₜₑₚᵣ) + "m:" + String.valueOf(ₛₑcₒₙdₛᵥ) + "s");
    }
    
    @Override
    public void startSocksOpenVPN() {
        this.runOnUiThread(new Runnable() {
            @Override
            public void run() {

             //   startOpenVPN();

            }
        });
    }
    @Override
    public void addStatus(String log) {
        this.runOnUiThread(new Runnable() {
            @Override
            public void run() {

                if(log.contains("Invalid Authentication!")){
                    showToast(log);
                } else if (log.contains("Disconnected")) {
                    
                    progress.setProgressWithAnimation((float) 0);
                    progress.setColor(getResources().getColor(R.color.primary_color));
                    disconnect_button.setTextColor(getResources().getColor(R.color.jx_start_bg));
                } else if (log.contains("Waiting for UDP response")) {
                    progress.setProgressWithAnimation((float) 60);
                } else if (log.contains("UDP is running")) {
                    
                    progress.setProgressWithAnimation((float) 100);
                    progress.setColor(getResources().getColor(R.color.jx_stop_bg));
                    disconnect_button.setTextColor(getResources().getColor(R.color.jx_stop_bg));
                }
            }
        });
    }
    @Override
    public void stopSocksOpenVPN() {

        this.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                enabledWidgets(true);
                stopUdp();
                stopV2ray();
                stopVPN();
                
            }
        });
    }
    private void stopV2ray() {
        V2rayController.StopV2ray(OpenVPNClient.this);
        StatisticsGraphData.getStatisticData().getDataTransferStats().stop();
        progress.setProgressWithAnimation((float) 0);
        progress.setColor(getResources().getColor(R.color.primary_color));
        disconnect_button.setTextColor(getResources().getColor(R.color.jx_start_bg));
        
    }

    ActivityResultLauncher<Intent> activityResultLauncher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
        if (result.getResultCode() == Activity.RESULT_OK) {
        //Toast.makeText(this, "Permission not granted.", Toast.LENGTH_LONG).show();
            try {
                startV2ray();
            } catch (JSONException e) {
                throw new RuntimeException(e);
            }
        } else {
            Toast.makeText(this, "Permission not granted.", Toast.LENGTH_LONG).show();
            
        }
    });

    private void prepareForConnection() {
        Intent vpnServicePrepareIntent = VpnService.prepare(this);
        if (vpnServicePrepareIntent != null) {
            activityResultLauncher.launch(vpnServicePrepareIntent);
            return;
        }

        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, POST_NOTIFICATIONS) != PermissionChecker.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{POST_NOTIFICATIONS}, 101);
            }
        }
    }


    @Override
    public void updateBytesTime() {
        this.runOnUiThread(new Runnable() {
            @Override
            public void run() {
              duration_view.setText(SocksDNSService.getTime());
              long d = StatisticsGraphData.getStatisticData().getDataTransferStats().getBytesReceived();
              config.setBytesIn(d + config.getBytesIn());
              long u = StatisticsGraphData.getStatisticData().getDataTransferStats().getBytesSent();
              config.setBytesOut(u + config.getBytesOut());
              bytes_in_view.setText(render_bandwidth(config.getBytesIn()));
              bytes_out_view.setText(render_bandwidth(config.getBytesOut()));
            }
        });
    }

    @Override
    public void updateState(String state, String logMessage, int localizedResId, ConnectionStatus level, Intent intent) {
        this.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                loadAd();
                //   startOpenVPN();
                setStarterButton();
                long e = 0;
                config.setBytesIn(e);
                config.setBytesOut(e);
            }
        });
    }
    
    public void checkUpdates()
    {
        final ServerUpdate su = new ServerUpdate((Context) this);
        su.setURL(BuildConfig.CONFIGLINK);
        try
        {
            su.setCurrentVersion(getJSONObject().getString("Version"));
        }
        catch (JSONException e)
        {}
        su.setUpdateListener(this);
        su.start();
    }
    
    public void setStarterButton() {

        String state = SkStatus.getLastState();
        boolean isRunning = SkStatus.isTunnelActive();
        TextView status =(TextView) findViewById(R.id.status);


           if (SkStatus.SSH_STARTING.equals(state)) {

                show_status("Connecting");
                //	starterButton.setEnabled(false);
            } else if (SkStatus.SSH_STOPPING.equals(state)) {

               show_status("Stopping");
                //	starterButton.setEnabled(false);
            }
            else {

            }
            if(SkStatus.getLastState().equals("NOPROCESS")){
                show_status(SkStatus.getLocalizedState("DISCONNECTED"));
                
            }else{
                status.setText(SkStatus.getLocalizedState(SkStatus.getLastState()) );
            }
              duration_view.setText(SocksDNSService.getTime());
              enabledWidgets(!isRunning);
              //
        //    starterButton.setText(resId);

    }
    private enum FinishOnConnect {
        DISABLED,
        ENABLED,
        ENABLED_ACROSS_ONSTART,
        PENDING
    }
    private enum ProfileSource {
        UNDEF,
        SERVICE,
        PRIORITY,
        PREFERENCES,
        SPINNER,
        LIST0
    }
    private static final int REQUEST_OFFLINE_UPDATE = 99;
    public static String USERNAME = "VPN_USERNAME";
    public static String PASSWORD = "VPN_PASSWORD";
    public static String SELECTED_PROFILE = "SELECTED_PROFILE";
    public static String SELECTED_NETWORK = "SELECTED_NETWORK";
    public static String SELECTED_NETWORK_INFO = "SELECTED_NETWORK_INFO";
    private SharedPreferences myPrefs;
    private SharedPreferences.Editor editor;
    private AlertDialog cBuiler;
    
    public void onCreate(Bundle savedInstanceState)
    {
        super.onCreate(savedInstanceState);
        Thread.setDefaultUncaughtExceptionHandler(new ExceptionHandlerUtils(this));
        Intent intent = getIntent();
        String str = TAG;
        Object[] objArr = new Object[S_BIND_CALLED];
        objArr[0] = intent.toString();
        Log.d(str, String.format("CLI: onCreate intent=%s", objArr));
        setContentView(R.layout.form);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        //setSupportActionBar((Toolbar)findViewById(R.id.toolbar));
        //EdgeToEdge.enable(this);
        //mTextViewCountDown = (TextView)findViewById(R.id.adsCardTimerTv);
		mButtonSet = (Button) findViewById(R.id.adsReady);
        mButtonSet.setOnClickListener(new View.OnClickListener() {
        @Override
        public void onClick(View view) {
        isAdShow = true;
        ((Button)findViewById(R.id.adsReady)).setText(isWaitingTimeRunning?"Please wait":"Add Time");
        if (OpenVPNClient.this.rewardedAd == null) {
        setupRewardedAd();
                //loadingAds();
        } else {
        showRewardedAd();
        }
        }
        });
        if (savedInstanceState == null) {
            V2rayController.init(this, R.drawable.ic_injector, "V2ray Android");
        }
        myPrefs = PreferenceManager.getDefaultSharedPreferences(this);
        editor = myPrefs.edit();
        this.prefs = new PrefUtil(PreferenceManager.getDefaultSharedPreferences(this));
        this.pwds = new PasswordUtil(PreferenceManager.getDefaultSharedPreferences(this));
        init_default_preferences(this.prefs);
        adContainerView = findViewById(R.id.ad_view_container);
        autoUpdate = false;
        showNoUpdate = false;
        checkUpdates();
        loadAd();
        load_ui_elements();
        load();
        myBottomNav();
        setBottomLayout();
        doBindService();
        dobindInjector();
        OnBackPressedDispatcher onBackPressedDispatcher = getOnBackPressedDispatcher();
        onBackPressedDispatcher.addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
            if (cBuiler != null) if (cBuiler.isShowing()) cBuiler.dismiss();
            View inflate = LayoutInflater.from(OpenVPNClient.this).inflate(R.layout.exit_dialog, null);
            cBuiler = new AlertDialog.Builder(OpenVPNClient.this).create();
            ((TextView)inflate.findViewById(R.id.exit_message)).setText("Do you want to minimize or exit?");
            inflate.findViewById(R.id.exit_btn_no).setOnClickListener(p1 -> {
            Intent startMain = new Intent(Intent.ACTION_MAIN);
                                startMain.addCategory(Intent.CATEGORY_HOME);
                                startMain.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                startActivity(startMain);
                cBuiler.dismiss();
            });
            inflate.findViewById(R.id.exit_btn_yes).setOnClickListener(p1 -> {
                if (android.os.Build.VERSION.SDK_INT >= 21) {
                                    finishAndRemoveTask();
                                } else {
                                    android.os.Process.killProcess(android.os.Process.myPid());
                                }
                                System.exit(0);
                cBuiler.dismiss();
            });
            cBuiler.setView(inflate);
            cBuiler.setCancelable(false);
            cBuiler.show();
            }
        });
        
        if (ActivityCompat.checkSelfPermission(OpenVPNClient.this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1234);
        }
        mFirstNotes();
        
        
        ConsentDebugSettings debugSettings = new ConsentDebugSettings.Builder(this).build();
        ConsentRequestParameters params = new ConsentRequestParameters.Builder()
        .setTagForUnderAgeOfConsent(false)
        .build();

    consentInformation = UserMessagingPlatform.getConsentInformation(this);
    consentInformation.requestConsentInfoUpdate(this,params,(ConsentInformation.OnConsentInfoUpdateSuccessListener) () -> {
    UserMessagingPlatform.loadAndShowConsentFormIfRequired(this,(ConsentForm.OnConsentFormDismissedListener) loadAndShowError -> {
              if (loadAndShowError != null) {
                // Consent gathering failed.
                Log.w(TAG, String.format("%s: %s",
                    loadAndShowError.getErrorCode(),
                    loadAndShowError.getMessage()));
              }

              // Consent has been gathered.
              if (consentInformation.canRequestAds()) {
                initializeMobileAdsSdk();
              }
            });
        },
        (ConsentInformation.OnConsentInfoUpdateFailureListener) requestConsentError -> {
          // Consent gathering failed.
          Log.w(TAG, String.format("%s: %s",
              requestConsentError.getErrorCode(),
              requestConsentError.getMessage()));
        });
        if (consentInformation.canRequestAds()) {
      initializeMobileAdsSdk();
    
    UserMessagingPlatform.showPrivacyOptionsForm(this,formError -> {
                if (formError != null) {
                  // Handle the error.
                }
              });
              }
    }
    
    private void initializeMobileAdsSdk() {
        if (isMobileAdsInitializeCalled.getAndSet(true)) {
          return;
        }
        MobileAds.setRequestConfiguration(new RequestConfiguration.Builder().build());
        new Thread(() -> {
            MobileAds.initialize(this, initializationStatus -> {});
            runOnUiThread(() -> {
                loadBanner();
                loadAd();
                if(!isAdShow)setupRewardedAd();
            });
        }).start();
    }
    
    private void mFirstNotes(){
        if (cBuiler != null) if (cBuiler.isShowing()) cBuiler.dismiss();
            View inflate = LayoutInflater.from(this).inflate(R.layout.notification_dialog, null);
            cBuiler = new AlertDialog.Builder(this).create();
            ((TextView)inflate.findViewById(R.id.notification_message)).setText("We have a Telegram support channel where we post\n" +
                    "and discuss about Settings, new Features, and also\n" +
                    "assist our Users.\n" +
                    "\n Would you like to join us there?");
            inflate.findViewById(R.id.notification_btn_no).setOnClickListener(p1 -> {
                cBuiler.dismiss();
            });
            inflate.findViewById(R.id.notification_btn_yes).setOnClickListener(p1 -> {
                try {
                    Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/+XsxwwR8CeOtlYjNl"));
                    startActivity(Intent.createChooser(intent, "launch Telegram"));
                } catch (Exception e) {
                    showToast("Please download the Telegram app");
                }
                cBuiler.dismiss();
            });
            cBuiler.setView(inflate);
            cBuiler.setCancelable(false);
            cBuiler.show();
    }

    private void myBottomNav () {
        LinearLayout cleardata = findViewById(R.id.n_clear);
        LinearLayout update = findViewById(R.id.b_update);
        LinearLayout c_exit = findViewById(R.id.c_exit);

        c_exit.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                AlertDialog.Builder builder = new AlertDialog.Builder(OpenVPNClient.this, R.style.technore_dialog);
                builder.setCancelable(true);
                builder.setMessage("Do you want to minimize or exit?");
                builder.setPositiveButton("Exit", new
                        DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int id) {
                                if (android.os.Build.VERSION.SDK_INT >= 21) {
                                    finishAndRemoveTask();
                                } else {
                                    android.os.Process.killProcess(android.os.Process.myPid());
                                }
                                System.exit(0);
                            }
                        });
                builder.setNeutralButton("Minimize", new
                        DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int id) {
                                Intent startMain = new Intent(Intent.ACTION_MAIN);
                                startMain.addCategory(Intent.CATEGORY_HOME);
                                startMain.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                startActivity(startMain);
                            }
                        });
                builder.show();
            }
        });

        update.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                showUpdateDialog();
            }
        });

        cleardata.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                showClearDataDialog();
            }
        });
    }

    private void load()
    {
        showNoUpdate = false;
        config = ConfigUtil.getInstance(this);
        
        //mServerLayout = findViewById(R.id.server_layout);
        
        
        progress = (CircleProgressBar) findViewById(R.id.custom_progressBar);
        progress.setColor(getResources().getColor(R.color.primary_color));
        
        mNetworkLayout = findViewById(R.id.network_layout);
        
        listProfiles = new ArrayList<JSONObject>();
        mServerAdapter = new ServerAdapter(this, listProfiles );
        profile_spin.setAdapter(mServerAdapter);
        loadServers();

        listNetwork = loadNetworks(); // This will now return the populated list
        networkAdapter = new NetworkSpinnerAdapter(this, listNetwork);
        //listNetwork = new ArrayList<JSONObject>();
        network_spin = (Spinner) findViewById(R.id.network_spin);
        //networkAdapter = new NetworkAdapter(this, listNetwork);
        network_spin.setAdapter(networkAdapter);
        //network_spin.setSelection(myPrefs.getInt(SELECTED_NETWORK, 0));
        network_spin.setOnItemSelectedListener(new OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
            showInterstitial();
            //network_spin.setBackgroundResource(R.drawable.fix_spin_frame);
                try {
                    JSONObject js = listNetwork.get(position);
                    editor.putString(SELECTED_NETWORK, js.getString("Name")).apply();
                    editor.putInt("network_position", position).apply();
                    TextView tunnel_type = findViewById(R.id.tunnel_type);
                    switch (js.getInt("TunnelType")) {
                        case 0:
                            tunnel_type.setText("DIRECT");
                            if (v2rayBroadCastReceiver != null) {
                                unregisterReceiver(v2rayBroadCastReceiver);
                                v2rayBroadCastReceiver = null;
                            }
                            ((LinearLayout) findViewById(R.id.server_spin_lay)).setVisibility(View.VISIBLE);
                            break;
                        case 1:
                        ((LinearLayout) findViewById(R.id.server_spin_lay)).setVisibility(View.VISIBLE);
                        break;
                        case 2:
                            tunnel_type.setText("INJECT");
                            if (v2rayBroadCastReceiver != null) {
                                unregisterReceiver(v2rayBroadCastReceiver);
                                v2rayBroadCastReceiver = null;
                            }
                            ((LinearLayout) findViewById(R.id.server_spin_lay)).setVisibility(View.VISIBLE);
                            break;
                        case 3:
                            tunnel_type.setText("SSL/TLS");
                            if (v2rayBroadCastReceiver != null) {
                                unregisterReceiver(v2rayBroadCastReceiver);
                                v2rayBroadCastReceiver = null;
                            }
                            ((LinearLayout) findViewById(R.id.server_spin_lay)).setVisibility(View.VISIBLE);
                            break;
                        case 4:
                        case 5:
                            tunnel_type.setText("SSL INJECT");
                            if (v2rayBroadCastReceiver != null) {
                                unregisterReceiver(v2rayBroadCastReceiver);
                                v2rayBroadCastReceiver = null;
                            }
                            ((LinearLayout) findViewById(R.id.server_spin_lay)).setVisibility(View.VISIBLE);
                            break;
                        case 6:
                            tunnel_type.setText("UDP");
                            if (v2rayBroadCastReceiver != null) {
                                unregisterReceiver(v2rayBroadCastReceiver);
                                v2rayBroadCastReceiver = null;
                            }
                            ((LinearLayout) findViewById(R.id.server_spin_lay)).setVisibility(View.GONE);
                            break;
                        case 7:
                            ((LinearLayout) findViewById(R.id.server_spin_lay)).setVisibility(View.GONE);
                            tunnel_type.setText("V2RAY");
                            v2rayBroadCastReceiver = new BroadcastReceiver() {
								@Override
								public void onReceive(Context context, Intent intent) {
								runOnUiThread(() -> {
										switch ((V2rayConstants.CONNECTION_STATES)Objects.requireNonNull(intent.getExtras().getSerializable(SERVICE_CONNECTION_STATE_BROADCAST_EXTRA))) {
											case CONNECTED:
												//status_view.setText("Connected");
												status_view.setTextColor(getResources().getColor(R.color.jx_stop_bg));
												progress.setProgressWithAnimation((float) 100);
												progress.setColor(getResources().getColor(R.color.jx_stop_bg));
												duration_view.setText(Objects.requireNonNull(intent.getExtras()).getString(SERVICE_DURATION_BROADCAST_EXTRA));
												bytes_in_view.setText(intent.getExtras().getString(SERVICE_DOWNLOAD_TRAFFIC_BROADCAST_EXTRA));
												bytes_out_view.setText(intent.getExtras().getString(SERVICE_UPLOAD_TRAFFIC_BROADCAST_EXTRA));
												enabledWidgets(false);
												
												//showInterstitial();
												V2rayController.getConnectedV2rayServerDelay(getApplicationContext(), delayResult -> runOnUiThread(() -> status_view.setText("connected : " + delayResult + "ms")));
												//V2rayController.getConnectedV2rayServerDelay(getApplicationContext(), delayResult -> runOnUiThread(() -> status_view.setText("connected : " + delayResult + "ms")));
												break;
											case DISCONNECTED:
												status_view.setText("Disconnected");
												status_view.setTextColor(getResources().getColor(R.color.accent_color));
												progress.setProgressWithAnimation((float) 0);
												progress.setColor(getResources().getColor(R.color.jx_start_bg));
												disconnect_button.setTextColor(getResources().getColor(R.color.primary_color));
												duration_view.setText("00:00:00");
												bytes_in_view.setText("0KB");
												bytes_out_view.setText("0KB");
												enabledWidgets(true);
												showInterstitial();
												
												break;

											case CONNECTING:
												status_view.setText("CONNECTING");
												progress.setProgressWithAnimation((float) 60);
												status_view.setTextColor(getResources().getColor(R.color.accent_color));
												break;

											default:
												break;
										}
										});
								}
							};
							if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
								registerReceiver(v2rayBroadCastReceiver, new IntentFilter(V2RAY_SERVICE_STATICS_BROADCAST_INTENT), RECEIVER_EXPORTED);
							} else {
								registerReceiver(v2rayBroadCastReceiver, new IntentFilter(V2RAY_SERVICE_STATICS_BROADCAST_INTENT));
							}
                            break;
                        case 8:
                            tunnel_type.setText("DIRECT");
                            ((LinearLayout) findViewById(R.id.server_spin_lay)).setVisibility(View.VISIBLE);
                            break;
                    }
                    setResult(RESULT_OK);
                    setSelectedNetworkInfo();
                } catch (Exception e) {
                    showToast(e.getMessage());
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {

            }
        });
        loadNetworks();
        network_spin.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_UP) {
                networkAdapter.showCustomSpinnerDialog(network_spin);
            }
            return true;
        });
        networkAdapter.setDropDownViewResource(android.R.layout.select_dialog_singlechoice);
        mServerAdapter.setDropDownViewResource(android.R.layout.select_dialog_singlechoice);

        myuser = (EditText) findViewById(R.id.myusername);
        mypass = (EditText) findViewById(R.id.mypassword);
        myuser.setText(myPrefs.getString(USERNAME,""));
        mypass.setText(myPrefs.getString(PASSWORD,""));

        profile_spin.setSelection(getServerSelected());
        if(myPrefs.getInt("network_position",0) <= listNetwork.size()){
            network_spin.setSelection(myPrefs.getInt("network_position",0));
        }
        findViewById(R.id.check_update).setOnClickListener(new OnClickListener() {

                @Override
                public void onClick(View p1)
                {
                    showNoUpdate = true;
                    autoUpdate = false;
                    showToast("Checking Updates");
                    checkUpdates();
                    // TODO: Implement this method
                }
                
            
        });
        
        findViewById(R.id.account_dialog).setOnClickListener(new OnClickListener() {

                @Override
                public void onClick(View p1)
                {
                    showAccountLogin();
                    // TODO: Implement this method
                }
                
            
        });
        
        findViewById(R.id.network_layout).setOnClickListener(new OnClickListener() {

                @Override
                public void onClick(View p1)
                {
                    Intent intent = new Intent(getApplicationContext(), SelectNetworkActivity.class);
                    startActivityForResult(intent, SelectNetworkActivity.SELECT_NETWORK_CODE);
                    // TODO: Implement this method
                }
                
            
        });


        BottomNavigationView bottomNavigationView = (BottomNavigationView) findViewById(R.id.navigationView);
        bottomNavigationView.setOnNavigationItemSelectedListener(
                new BottomNavigationView.OnNavigationItemSelectedListener() {
                    @Override
                    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
                        switch (item.getItemId()) {
                            case R.id.a_update:

                                AlertDialog.Builder builder3 = new AlertDialog.Builder(OpenVPNClient.this, R.style.technore_dialog);
                                builder3.setIcon(R.drawable.ic_app_icona);
                                builder3.setTitle("Config Updater");
                                builder3.setMessage("1.) Online Update - requires internet connection.\n\n2.) Clear Data - Clearing all settings.");
                                builder3.setPositiveButton("Online", new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface p1, int p2) {
                                        Checking();
                                        showNoUpdate = true;
                                        checkUpdates();
                                        showToast("Checking Updates");
                                    }
                                });
                                builder3.setNeutralButton("Clear Data", new DialogInterface.OnClickListener() {
                                    @SuppressLint("WrongConstant")
                                    @Override
                                    public void onClick(DialogInterface p1, int p2) {
                                        clearAppData();
                                    }
                                });
                                builder3.show();

                                return true;

                            case R.id.a_tweaks:
                                showCustomTweakDialog();
                                return true;

                            case R.id.a_exit:

                                AlertDialog.Builder builder = new AlertDialog.Builder(OpenVPNClient.this, R.style.technore_dialog);
                                builder.setCancelable(true);
                                builder.setMessage("Do you want to minimize or exit?");
                                builder.setPositiveButton("Exit", new
                                        DialogInterface.OnClickListener() {
                                            @Override
                                            public void onClick(DialogInterface dialog, int id) {
                                                if (android.os.Build.VERSION.SDK_INT >= 21) {
                                                    finishAndRemoveTask();
                                                } else {
                                                    android.os.Process.killProcess(android.os.Process.myPid());
                                                }
                                                System.exit(0);
                                            }
                                        });
                                builder.setNeutralButton("Minimize", new
                                        DialogInterface.OnClickListener() {
                                            @Override
                                            public void onClick(DialogInterface dialog, int id) {
                                                Intent startMain = new Intent(Intent.ACTION_MAIN);
                                                startMain.addCategory(Intent.CATEGORY_HOME);
                                                startMain.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                                startActivity(startMain);
                                            }
                                        });
                                builder.show();

                                return true;
                        }
                        return false;
                    }
                });


        if (SkStatus.isTunnelActive() && SkStatus.getLastState().equals(SkStatus.SSH_CONNECTED)) {
            addStatus("UDP is running");
        } else if (SkStatus.isTunnelActive()) {
            addStatus("Waiting for UDP response");
        }

        //mRememberMe.setOnCheckedChangeListener(OnCheckedChanged());
        

        //Utils.checkSign(this);
        AppRemote ar = new AppRemote(this);
        ar.setListener(new AppRemote.OnFinishListener() {

                @Override
                public void onFinish(boolean isDestroy, String message)
                {
                    if (isDestroy) {
                        showDialog(message);
                    }
                    // TODO: Implement this method
                }
            });
        try {
            ar.start();
        } catch (Exception e) {

        }
        setSelectedNetworkInfo();
        
    }


    public void menu_show(View v) {
        View z = getLayoutInflater().inflate(R.layout.wala, null);
        final ImageView mBack = (ImageView)z.findViewById(R.id.back_btn);
        final LinearLayout mUpdatez = (LinearLayout)z.findViewById(R.id.layout_updt);
        final LinearLayout mPrivacy = (LinearLayout)z.findViewById(R.id.layout_privacy);
        final LinearLayout mAbout = (LinearLayout)z.findViewById(R.id.layout_about);
        final AlertDialog builder = new AlertDialog.Builder(OpenVPNClient.this, R.style.technore_dialog).create();
        builder.setView(z);
        mBack.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View p1)
                {
                    //startActivity(new Intent(this, OpenVPNClient.class));
                    builder.dismiss();
                }
        });
        mUpdatez.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View p1)
                {
                    showInterstitial();
                    showUpdateDialog();
                    //showLog();
                    builder.dismiss();
                }
        });
        mPrivacy.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View p1)
                {
                showInterstitial();
                
            if (cBuiler != null) if (cBuiler.isShowing()) cBuiler.dismiss();
            View inflate = LayoutInflater.from(OpenVPNClient.this).inflate(R.layout.privacy_dialog, null);
            cBuiler = new AlertDialog.Builder(OpenVPNClient.this).create();
            ((TextView)inflate.findViewById(R.id.privacy_message)).setText("These terms and conditions outline the rules and regulations for the use of our Software. By accessing this Software we assume you accept these terms and conditions. Do not continue to use our service if you do not agree to take all of the terms and conditions stated on this page. The following terminology applies to these Terms and Conditions, Privacy Statement and Disclaimer Notice and all Agreements: Client, You and Your refers to you, the person log on this Software and compliant to the Company's terms and conditions. The Company, Ourselves, We, Our and Us, refers to our Company. Party, Parties, or Us, refers to both the Client and ourselves. All terms refer to the offer, acceptance and consideration of payment necessary to undertake the process of our assistance to the Client in the most appropriate manner for the express purpose of meeting the Client's needs in respect of provision of the Company's stated services, in accordance with and subject to, prevailing law of Netherlands. Any use of the above terminology or other words in the singular, plural, capitalization and/or he/she or they, are taken as interchangeable and therefore as referring to same.");
            inflate.findViewById(R.id.privacy_btn_yes).setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View p1)
                {
                cBuiler.dismiss();
                }
            });
            cBuiler.setView(inflate);
            cBuiler.setCancelable(false);
            cBuiler.show();
                    //startActivity(new Intent(this, OpenVPNClient.class));
                    builder.dismiss();
                }
        });
        mAbout.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View p1)
                {
                showInterstitial();
                AlertDialog.Builder ab = new AlertDialog.Builder(OpenVPNClient.this);
                ab.setTitle("About");
                ab.setIcon(R.drawable.ic_app_icona);
                ab.setMessage("A tool to bypass network restrictions & provide anonymousity\n\nRemodified by Kalyfex-Build");
                ab.setPositiveButton("OK", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {

                    }
                });
                ab.show();
                    //startActivity(new Intent(this, OpenVPNClient.class));
                    builder.dismiss();
                }
        });
        builder.show();
    }

    private void clearAppData() {

        AlertDialog.Builder builder = new AlertDialog.Builder(this, R.style.technore_dialog);
        builder.setIcon(R.drawable.ic_app_icona);
        builder.setTitle("Clear Setting/data");
        builder.setMessage("Are you sure you want to reset all the data?");
        builder.setPositiveButton("Yes", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface p1, int p2) {
                try {
                    // clearing app data
                    if (Build.VERSION_CODES.KITKAT <= Build.VERSION.SDK_INT) {
                        ((ActivityManager) getSystemService(ACTIVITY_SERVICE)).clearApplicationUserData(); // note: it has a return value!
                    } else {
                        String packageName = getApplicationContext().getPackageName();
                        Runtime runtime = Runtime.getRuntime();
                        runtime.exec("pm clear " + packageName);
                    }

                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        });
        builder.setNegativeButton("No", null);
        builder.show();
    }


    public ArrayList<JSONObject> loadNetworks() {
        try {
            if (listNetwork.size() > 0) {
                listNetwork.clear();
            }
            JSONArray network = getNetworksArray();
            for (int i = 0; i < network.length(); i++) {
                listNetwork.add(network.getJSONObject(i));
            }
            JSONArray sslnetwork = getSSLNetworks();
            for (int i = 0; i < sslnetwork.length(); i++) {
                listNetwork.add(sslnetwork.getJSONObject(i));
            }
            return listNetwork;
        } catch (Exception e) {
            showToast(e.getMessage());
        }
        return null;
    }
    private void setSelectedNetworkInfo()
    {
        try {
            TextView network_name = (TextView)findViewById(R.id.network_title);
            TextView network_info = (TextView)findViewById(R.id.network_info);
            ImageView iv = (ImageView)findViewById(R.id.network_icon);
            
            JSONObject js = getNetworkSelectedJson();
            network_name.setText(js.getString("Name"));
            String info = js.getString("Info");
            if (info.isEmpty()) {
                network_info.setText(info);
                network_info.setVisibility(View.VISIBLE);
            } else {
                network_info.setVisibility(View.GONE);
            }
            String name = js.getString("Name").toLowerCase();
            //tunnel_title.setText(js.getInt("TunnelType") == 0 ? "SSH/INJECT" : "SSH/SSL");
            setIcon(iv, getIcon(name));
        } catch (Exception e) {
            
        }
        // TODO: Implement this method
    }

    private int getIcon(String name)
    {
        if (name.contains("gtm")) {
            return(R.drawable.ic_globe);
        } else if (name.contains("omantel")) {
            return(R.drawable.ic_omantel);
        } else if (name.contains("gp")) {
            return(R.drawable.gphone);
        } else if (name.contains("lebara")) {
            return(R.drawable.ic_lebara);
        } else if (name.contains("tnt")) {
            return(R.drawable.ic_tnt);
        } else if (name.contains("vargin")) {
            return(R.drawable.ic_vargin);
        } else if (name.contains("facebook")) {
            return(R.drawable.ic_facebook);
        } else if (name.contains("google")) {
            return(R.drawable.ic_google);
        } else if (name.contains("youtube")) {
            return(R.drawable.ic_youtube);
        } else if (name.contains("instagram")) {
            return(R.drawable.ic_instagram);
        } else if (name.contains("iflix")) {
            return(R.drawable.ic_iflix);
        } else if (name.contains("snapchat")) {
            return(R.drawable.ic_snapchat);
        } else if (name.contains("twitter")) {
            return(R.drawable.ic_twitter);
        } else if (name.contains("neflix")) {
            return(R.drawable.ic_netflix);
        } else if (name.contains("mobile legends")) {
            return(R.drawable.ic_ml);
        } else if (name.contains("du")) {
            return(R.drawable.ic_du);
        } else if(name.contains("etisalat")) {
            return(R.drawable.ic_eti);
        } else if (name.contains("wifi")) {
            return(R.drawable.ic_wifi);
        } else if (name.contains("whatsapp")) {
            return(R.drawable.ic_whatsapp);
        } else if (name.contains("tiktok")) {
            return(R.drawable.ic_tiktok);
        } else if (name.contains("viber")) {
            return(R.drawable.ic_viber);
        } else if(name.contains("airtel")) {
            return(R.drawable.ic_airtel);
        } else if(name.contains("jawwy")) {
            return(R.drawable.ic_jawwy);
        } else if(name.contains("digi")) {
            return(R.drawable.ic_digi);
        }  else if(name.contains("airtel")) {
            return(R.drawable.ic_airtel);
        }  else if(name.contains("pubg")) {
            return(R.drawable.ic_pubg);
        }  else if(name.contains("playstore")) {
            return(R.drawable.ic_playstore);
        }  else if(name.contains("skype")) {
            return(R.drawable.ic_skype);
        }  else if(name.contains("telegram")) {
            return(R.drawable.ic_telegram);
        }  else if(name.contains("vivobee")) {
            return(R.drawable.ic_vivobee);
        }   else if(name.contains("ooredoo")) {
            if (!name.contains("free")) {
                return(R.drawable.ic_ooredoo);
            }
            return(R.drawable.ic_ooredoo_free);
        }   else if(name.contains("viva")) {
            return(R.drawable.ic_viva);
        }  else if(name.contains("progresif")) {
            return(R.drawable.ic_progresif);
        }  else if(name.contains("jio")) {
            return(R.drawable.ic_jio);
        }  else if(name.contains("flexi")) {
            return(R.drawable.ic_flexi);
        }  else if(name.contains("vodaphone")) {
            return(R.drawable.ic_vodafone);
        }  else if(name.contains("mobily")) {
            if (name.contains("free")) {
                return(R.drawable.ic_mobily_free);
            }
            return(R.drawable.ic_mobily);
        } else if(name.contains("zain")) {
            if (name.contains("free")) {
                return(R.drawable.ic_zain_free);
            }
            return(R.drawable.ic_zain);
        } else if(name.contains("banglalink")) {
            return(R.drawable.ic_banglalink);
        }  else if(name.contains("dhiraagu")) {
            return(R.drawable.ic_dhiraagu);
        }  else if(name.contains("dst")) {
            return(R.drawable.ic_dst);
        }  else if(name.contains("friendi")) {
            return(R.drawable.ic_friendi);
        }  else if(name.contains("grameen")) {
            return(R.drawable.ic_grameenphone);
        }  else if(name.contains("imagine")) {
            return(R.drawable.ic_imagine);
        }  else if(name.contains("kuwait zain")) {
            return(R.drawable.ic_kuwait_zain);
        }  else if(name.contains("lebera")) {
            return(R.drawable.ic_lebara);
        }  else if(name.contains("omantel")) {
            return(R.drawable.ic_omantel);
        }  else if(name.contains("progresif")) {
            return(R.drawable.ic_progresif);
        }  else if(name.contains("vodafone")) {
            return(R.drawable.ic_vodafone);
        }  else if(name.contains("robi")) {
            return(R.drawable.ic_robi);
        }  else if(name.contains("singtel")) {
            return(R.drawable.ic_singtel);
        }  else if(name.contains("stc")) {
            if (name.contains("free")) {
                return(R.drawable.ic_stc_free);
            }
            return(R.drawable.ic_stc);
        }  else if(name.contains("vargin")) {
            return(R.drawable.ic_vargin);
        }  else if(name.contains("starhub")) {
            return(R.drawable.starhub);
        }  else {
            return(R.drawable.ic_inject);
        }
        // TODO: Implement this method
        //return 0;
    }
    public void setIcon(ImageView iv, int icon)
    {
        iv.setImageResource(icon);
    }
    
    private void showFlipShareView(View v)
    {
        FlipShareView share=  new FlipShareView.Builder(this, v)
            //.addItem(new ShareItem("Logout", Color.WHITE, 0xff43549C, BitmapFactory.decodeResource(getResources(), R.drawable.ic_user)))
            .addItem(new ShareItem("Check Update", Color.WHITE, 0xff009900, BitmapFactory.decodeResource(getResources(), R.drawable.ic_updates)))
            .addItem(new ShareItem("Clear data", Color.WHITE, 0xffD9392D, BitmapFactory.decodeResource(getResources(), R.drawable.ic_delete)))
            .addItem(new ShareItem("Exit", Color.WHITE, 0xff57708A, BitmapFactory.decodeResource(getResources(), R.drawable.ic_exit)))
            //.addItem(new ShareItem("Logout", Color.WHITE, 0xff0280ff, BitmapFactory.decodeResource(getResources(), R.drawable.ic_power_on)))
            .setItemDuration(200)
            .setBackgroundColor(0x60000000)
            .setAnimType(FlipShareView.TYPE_HORIZONTAL)
            .create();

        share.setOnFlipClickListener(new FlipShareView.OnFlipClickListener() {

                @Override
                public void dismiss() {
                }


                @Override
                public void onItemClick(int n)
                {
                    switch (n) 
                    {

                        case 0:
                            {
                                showUpdateDialog();
                                return;

                            }
                        case 1:
                            showClearDataDialog();
                            break;
                        case 2:
                            finish();
                            break;

                    }
                }

            });


    }
    private String getConfigVersion()
    {
        String version = "Config Version: %s";
        // TODO: Implement this method
        try
        {
            return getJSONObject().getString("Version");
        }
        catch (JSONException e)
        {}
        return "1.0";
    }
    
    private CompoundButton.OnCheckedChangeListener OnCheckedChanged()
    {
        // TODO: Implement this method
        return new CompoundButton.OnCheckedChangeListener() {

            @Override
            public void onCheckedChanged(CompoundButton p1, boolean p2)
            {
                editor.putBoolean("RememberMe", p2).apply();
                // TODO: Implement this method
            }
            
            
        };
    }
    @Override
    public boolean onNavigationItemSelected(MenuItem p1)
    {
        /*switch (p1.getItemId()) {
            case R.id.menu_offline_update:
                showOfflineUpdate();
                break;
            case R.id.menu_clear_data:
                showClearDataDialog();
                break;
            case R.id.menu_add_tweak:
                showCustomTweakDialog();
                break;
            
        }*/
        // TODO: Implement this method
        return true;
    }


    void showUpdateDialog()
    {
        DialogInterface.OnClickListener DialogListener = new DialogInterface.OnClickListener() {

            @Override
            public void onClick(DialogInterface p1, int p2)
            {
                switch (p2) {
                    case DialogInterface.BUTTON_NEUTRAL:
                        showClearDataDialog();
                        break;
                    case DialogInterface.BUTTON_POSITIVE:
                        Checking();
                        showNoUpdate = true;
                        autoUpdate = false;
                        showToast("Checking Updates");
                        checkUpdates();
                        break;
                    case DialogInterface.BUTTON_NEGATIVE:
                        showOfflineUpdate();
                        break;
                }
                // TODO: Implement this method
            }
            

        };

        AlertDialog dialog = new AlertDialog.Builder(this, R.style.technore_dialog).create();
        dialog.setTitle("Config Updater");
        dialog.setMessage("1.) Online Update - Requires internet connection.\n\n2.) Offline Update - Needs to import .rj or .js file.\n\n3.) Clear Data - Clear all saved configs.");
        dialog.setButton(DialogInterface.BUTTON_NEUTRAL, "Clear Data", DialogListener);
        dialog.setButton(DialogInterface.BUTTON_POSITIVE, "Online", DialogListener);
        dialog.setButton(DialogInterface.BUTTON_NEGATIVE, "Offline", DialogListener);
        dialog.show();
        
    }
    private void showAccountLogin()
    {
        View v = getLayoutInflater().inflate(R.layout.login_activity, null);
        final EditText mUsername = (EditText)v.findViewById(R.id.login_username);
        final EditText mPassword = (EditText)v.findViewById(R.id.login_password);
        Button mLoginBtn = (Button)v.findViewById(R.id.login_button);
        
        mUsername.setText(prefs.get_string(USERNAME));
        mPassword.setText(prefs.get_string(PASSWORD));
        
        final AlertDialog builder = new AlertDialog.Builder(this).create();
        builder.setView(v);
        
        mLoginBtn.setOnClickListener(new OnClickListener() {

                @Override
                public void onClick(View p1)
                {
                    String user = mUsername.getText().toString();
                    String pass = mPassword.getText().toString();
                    if (user.isEmpty() || pass.isEmpty()) {
                        showToast("Username or Password is empty");
                        return;
                    }
                    prefs.set_string(USERNAME, user);
                    prefs.set_string(PASSWORD, pass);
                    builder.dismiss();
                    // TODO: Implement this method
                }
                
            
        });
        builder.show();
        // TODO: Implement this method
    }
    
    private void showOfflineUpdate()
    {
        if (ContextCompat.checkSelfPermission(getApplicationContext(), Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(OpenVPNClient.this, new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQUEST_OFFLINE_UPDATE);
        } else {
            showFilePicker();
        }
    }
    private void showCustomTweakDialog()
    {
        View v = getLayoutInflater().inflate(R.layout.custom_tweak_dialog, null);

        //final EditText mCustomTweakName = (EditText)v.findViewById(R.id.custom_tweak_name);
        final Spinner mTweakMode = (Spinner)v.findViewById(R.id.custom_tweak_mode);
        final TextView mTweakTitle = (TextView)v.findViewById(R.id.tweak_mode_title);
        mCustomTweakEdit = (EditText)v.findViewById(R.id.custom_tweak_edit);
        final EditText mCustomTweakProxy = (EditText)v.findViewById(R.id.custom_tweak_proxy);
        final EditText mCustomTweakProxyPort = (EditText)v.findViewById(R.id.custom_tweak_proxy_port);
        final Switch mUseDefProxy = (Switch)v.findViewById(R.id.custom_tweak_default_proxy);
        final View mcustom_proxy_layout = v.findViewById(R.id.custom_tweak_proxy_layout);
        final ImageView mCustomTweakGenerate = (ImageView)v.findViewById(R.id.custom_tweak_generate);

        mUseDefProxy.setChecked(true);
        if (mUseDefProxy.isChecked()) {
            mCustomTweakProxy.setText("[Default]");
            mCustomTweakProxy.setEnabled(false);
            mCustomTweakProxyPort.setText("8080");
        } else {
            mCustomTweakProxy.setEnabled(true);
            mCustomTweakProxy.setText("");
            mCustomTweakProxyPort.setText("");
        }
        String[] tweaks = {"HTTP", "SSL"};
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_dropdown_item_1line, tweaks);
        mTweakMode.setAdapter(adapter);
        mTweakMode.setSelection(0, false);
        //mTweakMode.setSelection(myPrefs.getInt("CustomTweakMode", 0));
        mTweakMode.setOnItemSelectedListener(new OnItemSelectedListener() {

                @Override
                public void onItemSelected(AdapterView<?> p1, View p2, int p3, long p4)
                {
                    if (p3 == 1) {
                        mCustomTweakGenerate.setVisibility(View.GONE);
                        mTweakTitle.setText("SNI Host");
                        mCustomTweakEdit.setHint("Ex: m.google.com");
                        mcustom_proxy_layout.setVisibility(View.GONE);
                    } else {
                        mCustomTweakGenerate.setVisibility(View.VISIBLE);
                        mTweakTitle.setText("Payload");
                        mCustomTweakEdit.setHint(getString(R.string.payload_hint));
                        mcustom_proxy_layout.setVisibility(View.VISIBLE);
                    }
                    editor.putInt("CustomTweakMode", p3).apply();
                    // TODO: Implement this method
                }

                @Override
                public void onNothingSelected(AdapterView<?> p1)
                {
                    // TODO: Implement this method
                }


            });


        mUseDefProxy.setOnCheckedChangeListener(new Switch.OnCheckedChangeListener() {

                @Override
                public void onCheckedChanged(CompoundButton p1, boolean p2)
                {
                    try {
                        if (p2) {
                            mCustomTweakProxy.setText("[Default]");
                            mCustomTweakProxy.setEnabled(false);
                            mCustomTweakProxyPort.setText("8080");
                        } else {
                            mCustomTweakProxy.setEnabled(true);
                            mCustomTweakProxy.setText("");
                            mCustomTweakProxyPort.setText("");
                        }
                        editor.putBoolean("UseDefProxy", p1.isChecked()).apply();
                    } catch (Exception e) {
                        showToast(e.getMessage());
                    }

                    // TODO: Implement this method
                }


            });

        Button save = (Button)v.findViewById(R.id.custok_tweak_save);

        final AlertDialog dialog = new AlertDialog.Builder(this).create();
        dialog.setTitle("Custom Tweak");
        dialog.setView(v);

        mCustomTweakGenerate.setOnClickListener(new OnClickListener() {

                @Override
                public void onClick(View p1)
                {
                    GeneratorHelper gh = new GeneratorHelper(OpenVPNClient.this);
                    gh.setCancelListener(OpenVPNClient.this);
                    gh.show();
                    // TODO: Implement this method
                }


            });

        save.setOnClickListener(new OnClickListener() {

                @Override
                public void onClick(View p1)
                {
                    int tweak_mode = mTweakMode.getSelectedItemPosition();
                    if (tweak_mode == 0) {
                        String payload = mCustomTweakEdit.getText().toString();
                        String proxy = mCustomTweakProxy.getText().toString();
                        String port = mCustomTweakProxyPort.getText().toString();

                        if (payload.isEmpty() || proxy.isEmpty() || port.isEmpty()) {
                            showToast("Pleass full fill the fields");
                        } else {
                            config.setHTTPayload(payload);
                            config.setProxy(proxy);
                            config.setProxyPort(port);
                            config.setTunnelType(ConfigUtil.MODE_SSH_HTTP_PROXY);
                            dialog.dismiss();
                        }

                    } else {
                        String sni = mCustomTweakEdit.getText().toString();
                        if (sni.isEmpty()) {
                            showToast("Please full fill the fields");
                        } else {
                            config.setSni(sni);
                            config.setTunnelType(ConfigUtil.MODE_SSL_DIRECT);
                            dialog.dismiss();
                        }
                    }
                    // TODO: Implement this method
                }


            });
        dialog.show();
    }

    @Override
    public void onCancel()
    {
       // mCustomTweakSw.setChecked(false);
        // TODO: Implement this method
    }

    @Override
    public void onGenerate(String payload)
    {
        if (mCustomTweakEdit == null) {
            return;
        }
        mCustomTweakEdit.setText(payload);
        // TODO: Implement this method
    }
    

    @Override
    public JSONArray getNetworksArray()
    {
        // TODO: Implement this method
        return super.getNetworksArray();
    }

    @Override
    public JSONArray getSSLNetworks()
    {
        // TODO: Implement this method
        return super.getSSLNetworks();
    }
    private int getServerSelected()
    {
        try {
            for (int i = 0; i < listProfiles.size(); i++) {
                if (myPrefs.getString(SELECTED_PROFILE, "").equals(listProfiles.get(i))) {
                    return i;
                }
            }
        } catch (Exception e) {

        }
        // TODO: Implement this method
        return 0;
    }
    @Override
    public void onCheckedChanged(RadioGroup p1, int p2)
    {
        
        // TODO: Implement this method
    }
    
    private void enableNetworks(boolean p0)
    {
        mNetworkLayout.setEnabled(p0);
        // TODO: Implement this method
    }
    
    protected void showDialog(String msg)
    {
        new AlertDialog.Builder(this).setTitle("Attention").
            setMessage(msg).
            setCancelable(false).
            setPositiveButton("Ok",new DialogInterface.OnClickListener() {

                @Override
                public void onClick(DialogInterface p1, int p2)
                {
                    android.os.Process.killProcess(android.os.Process.myPid());
                    System.exit(0);
                    finish();
                    // TODO: Implement this method
                }


            }).show();
    }



    private Comparator<JSONObject> NetworkNameComparator()
    {
        // TODO: Implement this method
        return new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject p1, JSONObject p2)
            {
                // TODO: Implement this method
                try
                {
                    return String.valueOf(p2.getInt("Priority")).compareTo(String.valueOf(p1.getInt("Priority")));
                } catch (JSONException e)
                {}
                return 0;
            }
        };
    }
    public void loadServers()
    {
        try {
            for (File f: getFilesDir().listFiles()) {
                if (f.getAbsolutePath().toLowerCase().endsWith(".ovpn")) {
                    f.delete();
                }
            }
            if (listProfiles.size() > 0) {
                listProfiles.clear();
            }
            
            PasswordCache.init(this);
            JSONArray serversArray = getServersArray();
            for (int i = 0; i < serversArray.length(); i++) {
                JSONObject server = serversArray.getJSONObject(i);
                String server_name = server.getString("Name");
                String server_ip = server.getString("ServerIPHost");
                String server_port = server.getString("OpenVPNTCPPort");
                String ovpn_config = VPNUtil.decrypt(server.getString("OpenVPNConfig"));
                boolean isCustomConfig = server.getBoolean("isCustomConfig");
                ConfigParser parser = new ConfigParser();
                if (isCustomConfig) {
                    StringReader mReader = new StringReader(ovpn_config);
                    parser.parseConfig(mReader);
                } else {
                    parser.parseConfig(new InputStreamReader(getResources().openRawResource(R.raw.config)));
                }
                VpnProfile vp = parser.convertProfile();
                Connection mConnection = vp.mConnections[0];
                mConnection.mServerName = server_ip;
                mConnection.mServerPort = server_port;
                mConnection.mUseCustomConfig = true;
                //mConnection.mCustomConfiguration = String.format("http-retry 1\nhttp-rertry-max 3\nhttp-proxy %s", "127.0.0.1 8989");

                String encoded_name = String.format("%s.ovpn", URLEncoder.encode(server_name, "UTF-8"));
                String config = vp.getConfigFile(this, true);
                File dir = new File(getFilesDir(), encoded_name);
                OutputStream out = new FileOutputStream(dir);
                out.write(config.getBytes());
                out.flush();
                out.close();
                
                listProfiles.add(serversArray.getJSONObject(i));
                mServerAdapter.notifyDataSetChanged();
            }
        } catch (Exception e) {
            showToast("Server Error: " + e.getMessage());
        }
    }
    
    



    private void showFilePicker()
    {
        DialogProperties dp = new DialogProperties();

        dp.selection_mode = DialogConfigs.SINGLE_MODE;
        dp.selection_type = DialogConfigs.FILE_SELECT;
        dp.root = Environment.getExternalStorageDirectory();

        FilePickerDialog picker = new FilePickerDialog(this, dp);
        picker.setTitle("Select JsonFile");
        picker.setDialogSelectionListener(new DialogSelectionListener()
            {

                @Override
                public void onSelectedFilePaths(String[] files)
                {
                    for (String file: files) {
                        if (file.endsWith(".js") || file.endsWith(".rj")) {
                            try {
                                File jsFile = new File(file);
                                try {
                                    String securedJs = readStream(new FileInputStream(jsFile));
                                    String js = Utils.Parser.parseToString(securedJs);
                                    OutputStream output = new FileOutputStream(new File(getFilesDir(), "Servers.js"));
                                    output.write(js.toString().getBytes());
                                    output.flush();
                                    output.close();
                                
                                    
                                    restart();
                                } catch (Exception e) {
                                    showToast(String.format("Update Error: %s - %s", e.getClass().getName(), e.getMessage()));
                                }
                                
                            } catch (Exception e) {
                                showToast("Error deleting old files");
                            }
                        } else {
                            showToast("The file extension must end with .js");
                        }
                    }
                    
                    // TODO: Implement this method
                }


            });
        picker.setPositiveBtnName("Select");
        picker.setNegativeBtnName("Cancel");
        picker.show();
        // TODO: Implement this method
    }
    private void Checking()
    {
        final AlertDialog.Builder alert = new AlertDialog.Builder(this, R.style.technore_dialog);
        View mView = getLayoutInflater().inflate(R.layout.dialogyy,  null);
        alert.setView(mView);



        final AlertDialog alertDialog = alert.create();
        alertDialog.setCancelable(true);
        final Button okbtn = (Button) mView.findViewById(R.id.okbhhhhtn);


        alertDialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface dialog) {
                final Button okbtn = (Button) mView.findViewById(R.id.okbhhhhtn);
                new CountDownTimer(800, 1000) {
                    @Override
                    public void onTick(long f) {
                    }

                    @Override
                    public void onFinish() {
                        if (alertDialog.isShowing())
                            alertDialog.dismiss();
                    }
                }.start();
            }
        });
        alertDialog.show();


    }

    @Override
    public void onShowUpdate(final String newVersion)
    {
        final AlertDialog.Builder alert = new AlertDialog.Builder(this, R.style.technore_dialog);
        View mView = getLayoutInflater().inflate(R.layout.dialog_layout,  null);
        alert.setView(mView);

        final AlertDialog alertDialog = alert.create();
        alertDialog.setCancelable(true);
       final TextView nobt = (TextView) mView.findViewById(R.id.nobuhhthht);


        try {
            nobt.setText(getJSONObject().getString("Notes"));
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
        final Button chancelBTN = (Button) mView.findViewById(R.id.chancelBTN);

        chancelBTN.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View mView) {
                if (autoUpdate) {

                    for (File f: getFilesDir().listFiles()) {
                        if (f.getAbsolutePath().endsWith(".ovpn")) {
                            f.delete();
                        }
                    }
                    restart();
                    return;

                }
                try {
                    restart();
                } catch (Exception e) {
                    //restart();
                    //showToast("Error deleting old files");
                }
                alertDialog.dismiss();
            }
        });

        alertDialog.setCancelable(false);
        alertDialog.show();
    }
    @Override
    public void onNoUpdateAvailable(String oldVersion)
    {
        AlertDialog.Builder ab = new AlertDialog.Builder(this);
        ab.setTitle("No Update");
        ab.setMessage("Sorry there's no Update Available. Your current Server Version is " + oldVersion);
        ab.setPositiveButton("Ok", null);
       // if (showNoUpdate) {
            Toast.makeText(OpenVPNClient.this,"No Update Available!",Toast.LENGTH_SHORT).show();
        //    ab.show();
       // }
    }

    @Override
    public void onUpdateError(String error)
    {
        //showToast(error);
        // TODO: Implement this method
    }
    private void restart()
    {
        load();
        int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_CANCEL_CURRENT : PendingIntent.FLAG_CANCEL_CURRENT;
        Intent mStartActivity = new Intent(this, OpenVPNClient.class);
        int mPendingIntentId = 123456;
        PendingIntent mPendingIntent = PendingIntent.getActivity(this, mPendingIntentId,    mStartActivity, flags);
        android.app.AlarmManager mgr = (android.app.AlarmManager)this.getSystemService(Context.ALARM_SERVICE);
        mgr.set(android.app.AlarmManager.RTC, System.currentTimeMillis() + 100, mPendingIntent);
        this.finishAffinity();
        this.startActivity(mStartActivity);
    }

    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String str = TAG;
        Object[] objArr = new Object[S_BIND_CALLED];
        objArr[0] = intent.toString();
        Log.d(str, String.format("CLI: onNewIntent intent=%s", objArr));
        setIntent(intent);
    }
    
    protected void post_bind() {
        Log.d(TAG, "CLI: post bind");
        this.startup_state |= S_BIND_CALLED;
        process_autostart_intent(is_active());
        render_last_event();
    }

    public boolean onCreateOptionsMenu(Menu menu)
    {
        //getMenuInflater().inflate(R.menu.main_menu, menu);
        
        return true;
    }
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            
            case R.id.menu_update:
                showNoUpdate = true;
                showToast("Checking Updates");
                checkUpdates();
                return true;
            case R.id.menu_clear_data:
                showClearDataDialog();
                return true;

        }
        return super.onOptionsItemSelected(item);
    }
    
    public void event(EventMsg ev) {
        render_event(ev, RETAIN_AUTH, is_active(), RETAIN_AUTH);
    }

    private void render_last_event() {
        boolean active = is_active();
        EventMsg ev = get_last_event();
        if (ev != null) {
            render_event(ev, true, active, true);
        } else if (n_profiles_loaded() > 0) {
            render_event(EventMsg.disconnected(), true, active, true);
        } else {
            hide_status();
            ui_setup(active, UIF_RESET, null);
            show_progress(0, active);
        }
        EventMsg pev = get_last_event_prof_manage();
        if (pev != null) {
            render_event(pev, true, active, true);
        }
    }

    private boolean show_conn_info_field(String text, int field_id, int row_id) {
        int i = 0;
        boolean vis = text.length() > 0 ? true : RETAIN_AUTH;
        TextView tv = (TextView) findViewById(field_id);
        View row = findViewById(row_id);
        tv.setText(text);
        if (!vis) {
            i = 8;
        }
        row.setVisibility(i);
        return vis;
    }

    private void reset_conn_info() {
        show_conn_info(new ClientAPI_ConnectionInfo());
    }

    private void show_conn_info(ClientAPI_ConnectionInfo ci) {
        this.info_group.setVisibility((((((((RETAIN_AUTH | show_conn_info_field(ci.getVpnIp4(), R.id.ipv4_addr, R.id.ipv4_addr_row)) | show_conn_info_field(ci.getVpnIp6(), R.id.ipv6_addr, R.id.ipv6_addr_row)) | show_conn_info_field(ci.getUser(), R.id.user, R.id.user_row)) | show_conn_info_field(ci.getClientIp(), R.id.client_ip, R.id.client_ip_row)) | show_conn_info_field(ci.getServerHost(), R.id.server_host, R.id.server_host_row)) | show_conn_info_field(ci.getServerIp(), R.id.server_ip, R.id.server_ip_row)) | show_conn_info_field(ci.getServerPort(), R.id.server_port, R.id.server_port_row)) | show_conn_info_field(ci.getServerProto(), R.id.server_proto, R.id.server_proto_row) ? View.VISIBLE : View.GONE);
        set_visibility_stats_expansion_group();
    }

    private void set_visibility_stats_expansion_group() {
        int i = 0;
        boolean expand_stats = this.prefs.get_boolean("expand_stats", RETAIN_AUTH);
        View view = this.stats_expansion_group;
        if (!expand_stats) {
            i = 8;
        }
        view.setVisibility(i);
        this.details_more_less.setText(expand_stats ? R.string.touch_less : R.string.touch_more);
    }

    private void render_event(EventMsg ev, boolean reset, boolean active, boolean cached) {
        int flags = ev.flags;
        if (ev.is_reflected(this)) {
            flags |= UIF_REFLECTED;
        }
        if (reset || (flags & 8) != 0 || ev.profile_override != null) {
            ui_setup(active, UIF_RESET | flags, ev.profile_override);
            
        } else if (ev.res_id == R.string.core_thread_active) {
            active = true;
            ui_setup(true, flags, null);
            enabledWidgets(false);
        } else if (ev.res_id == R.string.core_thread_inactive) {
            active = RETAIN_AUTH;
            ui_setup(RETAIN_AUTH, flags, null);
            if (!(config.getTunnelType() == ConfigUtil.MODE_OVPN_DIRECT_UDP)) {
                enabledWidgets(InjectorService.isRunning ? false : true);
            } else {
                enabledWidgets(true);
            }
        }
        
        switch (ev.res_id) {
            case R.string.connected /*2131034168*/:
                progress.setColor(getResources().getColor(R.color.jx_stop_bg));
                disconnect_button.setTextColor(getResources().getColor(R.color.jx_stop_bg));
                this.main_scroll_view.fullScroll(33);
                enabledWidgets(false);
                
                break;
            case R.string.auth_failed:
                stopVPN();
                showAuthFailedDialog();
                status_view.setTextColor(Color.RED);
                status_view.setText("Invalid Account!");
                break;
            case R.string.info_msg /*2131034237*/:
                if (ev.info.startsWith("OPEN_URL:")) {
                    Intent intent = new Intent("android.intent.action.VIEW", Uri.parse(ev.info.substring(9)));
                    intent.putExtra("com.android.browser.application_id", getPackageName());
                    if (intent.resolveActivity(getPackageManager()) != null) {
                        startActivity(intent);
                        break;
                    }
                }
                break;
            case R.string.tap_not_supported /*2131034362*/:
                if (!cached) {
                    ok_dialog(resString(R.string.tap_unsupported_title), resString(R.string.tap_unsupported_error));
                    break;
                }
                break;
            case R.string.tun_iface_create /*2131034371*/:
                if (!cached) {
                    ok_dialog(resString(R.string.tun_ko_title), resString(R.string.tun_ko_error));
                    break;
                }
                break;
            case R.string.warn_msg /*2131034390*/:
                this.delayed_finish_on_connect = FinishOnConnect.PENDING;
                final AppCompatActivity self = this;
                ok_dialog(resString(R.string.warning_title), ev.info, new Runnable() {
                    public void run() {
                        if (!(OpenVPNClient.this.delayed_finish_on_connect == FinishOnConnect.PENDING || OpenVPNClient.this.delayed_finish_on_connect == FinishOnConnect.DISABLED)) {
                            self.finish();
                        }
                        OpenVPNClient.this.delayed_finish_on_connect = FinishOnConnect.DISABLED;
                    }
                });
                break;
        }
        if (ev.priority >= S_BIND_CALLED) {
            if (ev.icon_res_id >= 0) {
                show_status_icon(ev.icon_res_id);
            }
            if (ev.res_id == R.string.connected) {
                progress.setProgressWithAnimation(0.0f);
                showExpireDate();
                showNoUpdate = false;
                autoUpdate = true;
                showNotice();
                loadAd();
                
                show_status(ev.res_id);
                if (ev.conn_info != null) {
                    show_conn_info(ev.conn_info);
                }

            } else if (ev.info.length() > 0) {
                Object[] objArr = new Object[S_ONSTART_CALLED];
                objArr[0] = resString(ev.res_id);
                objArr[S_BIND_CALLED] = ev.info;
                show_status(String.format("%s : %s", objArr));
            } else {
                show_status(ev.res_id);
                if (ev.res_id == R.string.disconnected) {
                    
                    if (!(config.getTunnelType() == ConfigUtil.MODE_UDP || config.getTunnelType() == ConfigUtil.MODE_V2RAY)) {
                        progress.setProgressWithAnimation(0.0f);
                        progress.setColor(getResources().getColor(R.color.primary_color));
                        disconnect_button.setTextColor(getResources().getColor(R.color.jx_start_bg));
                    }
                }
            }
        }
    
        show_progress(ev.progress, active);
        show_stats();
        if (ev.res_id == R.string.connected && this.finish_on_connect != FinishOnConnect.DISABLED) {
            if (this.prefs.get_boolean("autostart_finish_on_connect", RETAIN_AUTH)) {
               //Activity self = this;
                if (this.delayed_finish_on_connect == FinishOnConnect.PENDING) {
                    this.delayed_finish_on_connect = this.finish_on_connect;
                    return;
                }
                new Handler().postDelayed(new Runnable() {
                    public void run() {
                        if (OpenVPNClient.this.finish_on_connect != FinishOnConnect.DISABLED) {
                            finish();
                        }
                    }
                }, 1000);
                return;
            }
            this.finish_on_connect = FinishOnConnect.DISABLED;
        }
    }

    private void stop_service() {
        submitDisconnectIntent(true);
    }

    private void stop() {
        cancel_stats();
        doUnbindService();
        unbindInjector();
        if (this.stop_service_on_client_exit) {
            Log.d(TAG, "CLI: stopping service");
            stop_service();
        }
    }

    protected void onStop() {
        Log.d(TAG, "CLI: onStop");
        cancel_stats();
        super.onStop();
    }

    @Override
    protected void onResume()
    {
        isAdShow = false;
        TIMER_SECOND_LEFT = getCount();
        geCountDownTimer(TIMER_SECOND_LEFT);
        //
        SkStatus.addStateListener(this);
        DNSTunnelThread.setSocksListener(this);
        SocksDNSService.setTunListener(this);
        new Timer().schedule(new TimerTask()
            {
                @Override
                public void run()
                {
                    runOnUiThread(new Runnable()
                        {
                            @Override
                            public void run()
                            {
                                TextView iplocal = (TextView) findViewById(R.id.iplocal);
                                iplocal.setText("IP: " + Utils.getLocalIP());
                            }
                        });
                }
            }, 0,1000);
        String version = getConfigVersion();
        profile_spin.setSelection(getServerSelected());
        if(myPrefs.getInt("network_position",0) <= listNetwork.size()){
            network_spin.setSelection(myPrefs.getInt("network_position",0));
        }
        if(myPrefs.getInt("MyProfile", 0) <= listProfiles.size()){
            profile_spin.setSelection(myPrefs.getInt("MyProfile", 0));
        }
        showNotice();
        //checkUpdates();
        TextView configversion = (TextView) findViewById(R.id.config_version);
        configversion.setText(version);

        if (adView != null) {
            adView.resume();
        }

        super.onResume();
    }
    private String getNetworkType()
    {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkInfo info = cm.getActiveNetworkInfo();

        if (info != null) {
            return info.getTypeName();
        }
        return "";
    }
    protected void onStart() {
        super.onStart();
        Log.d(TAG, "CLI: onStart");
        this.startup_state |= S_ONSTART_CALLED;
        if (this.finish_on_connect == FinishOnConnect.ENABLED) {
            this.finish_on_connect = FinishOnConnect.ENABLED_ACROSS_ONSTART;
        }
        boolean active = is_active();
        if (active) {
            schedule_stats();
        }
        if (process_autostart_intent(active)) {
            ui_setup(active, UIF_RESET, null);
        }
    }
    
    private void loadBanner() {
    // Create a new ad view.
    adView = new AdView(this);
    adView.setAdUnitId(BuildConfig.BANNERID);
    adView.setAdSize(getAdSize());
    // Replace ad container with new ad view.
    adContainerView.removeAllViews();
    adContainerView.addView(adView);

    // Start loading the ad in the background.
    AdRequest adRequest = new AdRequest.Builder().build();
    adView.loadAd(adRequest);
  }
  private AdSize getAdSize() {
    // Determine the screen width (less decorations) to use for the ad width.
    Display display = getWindowManager().getDefaultDisplay();
    DisplayMetrics outMetrics = new DisplayMetrics();
    display.getMetrics(outMetrics);

    float density = outMetrics.density;

    float adWidthPixels = adContainerView.getWidth();

    // If the ad hasn't been laid out, default to the full screen width.
    if (adWidthPixels == 0) {
      adWidthPixels = outMetrics.widthPixels;
    }

    int adWidth = (int) (adWidthPixels / density);
    return AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(this, adWidth);
  }

    
    private void loadAd() {
    if (adIsLoading || mInterstitialAd != null) {
      return;
    }
    adIsLoading = true;
		AdRequest adRequest = new AdRequest.Builder().build();
		InterstitialAd.load(
			this,BuildConfig.INTERSTITIALID,
			adRequest,
			new InterstitialAdLoadCallback() {
				@Override
				public void onAdLoaded(@NonNull InterstitialAd interstitialAd) {
					OpenVPNClient.this.mInterstitialAd = interstitialAd;
                    adIsLoading = false;
					interstitialAd.setFullScreenContentCallback(
						new FullScreenContentCallback() {
							@Override
							public void onAdDismissedFullScreenContent() {
								OpenVPNClient.this.mInterstitialAd = null;

							}

							@Override
							public void onAdFailedToShowFullScreenContent(AdError adError) {
								OpenVPNClient.this.mInterstitialAd = null;

							}

							@Override
							public void onAdShowedFullScreenContent() {

							}
						});
				}

				@Override
				public void onAdFailedToLoad(@NonNull LoadAdError loadAdError) {
					OpenVPNClient.this.mInterstitialAd = null;


				}
			});
	}

    private void showInterstitial() {
        if (mInterstitialAd != null) {
            mInterstitialAd.show(this);
        } else {
            Log.d("TAG", "The interstitial ad wasn't ready yet.");
        }
    }

    protected void onDestroy() {
        if (timer != null) {
            timer.cancel();
        }
        if (adView != null) {
            adView.destroy();
        }
        stop();
        SkStatus.removeStateListener(this);
        if (v2rayBroadCastReceiver != null) {
            unregisterReceiver(v2rayBroadCastReceiver);
            v2rayBroadCastReceiver = null;
        }
        Log.d(TAG, "CLI: onDestroy called");
        super.onDestroy();
    }

    private boolean process_autostart_intent(boolean active) {
        if ((this.startup_state & REQUEST_IMPORT_PKCS12) == REQUEST_IMPORT_PKCS12) {
            Intent intent = getIntent();
            String apn_key = "net.openvpn.openvpn.AUTOSTART_PROFILE_NAME";
            String apn = intent.getStringExtra(apn_key);
            if (apn != null) {
                this.autostart_profile_name = null;
                String str = TAG;
                Object[] objArr = new Object[S_BIND_CALLED];
                objArr[0] = apn;
                Log.d(str, String.format("CLI: autostart: %s", objArr));
                intent.removeExtra(apn_key);
                if (!active) {
                    ProfileList proflist = profile_list();
                    if (proflist == null || proflist.get_profile_by_name(apn) == null) {
                        ok_dialog(resString(R.string.profile_not_found), apn);
                    } else {
                        this.autostart_profile_name = apn;
                        return true;
                    }
                } else if (!current_profile().get_name().equals(apn)) {
                    this.autostart_profile_name = apn;
                    submitDisconnectIntent(RETAIN_AUTH);
                }
            }
        }
        return RETAIN_AUTH;
    }

    private void cancel_ui_reset() {
        this.ui_reset_timer_handler.removeCallbacks(this.ui_reset_timer_task);
    }

    private void schedule_ui_reset(long delay) {
        cancel_ui_reset();
        this.ui_reset_timer_handler.postDelayed(this.ui_reset_timer_task, delay);
    }

    private void hide_status() {
        this.status_view.setVisibility(View.GONE);
    }

    private void show_status(String text) {
        this.status_view.setVisibility(View.VISIBLE);
        if (!text.contains("127.0.0.1")) {
            this.status_view.setText(text);
        }
        if (text.equals( getString(R.string.auth_failed))) {
            status_view.setTextColor(Color.RED);
            status_view.setText("Invalid Account!");
            return;
        }
        if (text.equals(getString(R.string.disconnected)) || text.equals(getString(R.string.auth_failed))) {
            status_view.setTextColor(getResources().getColor(R.color.accent_color));
            status_view.setText("Disconnected");
            showInterstitial();
            
            return;
        }
        if (text.equals(getString(R.string.connected))) {
            status_view.setTextColor(getResources().getColor(R.color.connect_color));
            showInterstitial();
            loadAd();
            
            return;
        }
        status_view.setTextColor(getResources().getColor(R.color.accent_color));
    }

    private void show_status(int res_id) {
        this.status_view.setVisibility(View.VISIBLE);
        if (!getString(res_id).contains("127.0.0.1")) {
            this.status_view.setText(res_id);
        }
        //disconnect_button.setTextColor(Color.BLACK);
       // disconnect_button.setBackgroundResource(R.drawable.button_connect);
        //disconnect_button.setText(getString(res_id));
        
        if (res_id == R.string.auth_failed) {
            status_view.setTextColor(Color.RED);
            status_view.setText("Invalid Account!");
            return;
        }
        if (res_id == R.string.disconnected || res_id == R.string.auth_failed) {
            status_view.setTextColor(getResources().getColor(R.color.accent_color));
            status_view.setText("Disconnected");
           // disconnect_button.setText("Disconnect");
           showInterstitial();
           
            return;
        }
        if (res_id == R.string.connected) {
            //disconnect_button.setTextColor(Color.WHITE);
           // disconnect_button.setBackgroundResource(R.drawable.button_disconnect);
            status_view.setTextColor(Color.GREEN);
            showInterstitial();
            loadAd();
            
            return;
        }
        status_view.setTextColor(getResources().getColor(R.color.accent_color));
    }

    private void show_status_icon(int res_id) {
        this.status_icon_view.setImageResource(res_id);
    }

    private void show_progress(int progress, boolean active) {
        if (!(config.getTunnelType() == ConfigUtil.MODE_UDP || config.getTunnelType() == ConfigUtil.MODE_V2RAY)) {
            this.progress.setProgressWithAnimation((float) progress);
        }
    }


    private void cancel_stats() {
        this.stats_timer_handler.removeCallbacks(this.stats_timer_task);
    }

    private void schedule_stats() {
        cancel_stats();
        this.stats_timer_handler.postDelayed(this.stats_timer_task, 1000);
    }

    private static String render_bandwidth(long bw) {
        String postfix;
        float div;
        Object[] objArr;
        float bwf = (float) bw;
        if (bwf >= 1.0E12f) {
            postfix = "TB";
            div = 1.09951163E12f;
        } else if (bwf >= 1.0E9f) {
            postfix = "GB";
            div = 1.07374182E9f;
        } else if (bwf >= 1000000.0f) {
            postfix = "MB";
            div = 1048576.0f;
        } else if (bwf >= 1000.0f) {
            postfix = "KB";
            div = 1024.0f;
        } else {
            objArr = new Object[S_BIND_CALLED];
            objArr[0] = Float.valueOf(bwf);
            return String.format("%.0f KB", objArr);
        }
        objArr = new Object[S_ONSTART_CALLED];
        objArr[0] = Float.valueOf(bwf / div);
        objArr[S_BIND_CALLED] = postfix;
        return String.format("%.2f %s", objArr);
    }

    private String render_last_pkt_recv(int sec) {
        if (sec >= 3600) {
            return resString(R.string.lpr_gt_1_hour_ago);
        }
        String resString;
        Object[] objArr;
        if (sec >= 120) {
            resString = resString(R.string.lpr_gt_n_min_ago);
            objArr = new Object[S_BIND_CALLED];
            objArr[0] = Integer.valueOf(sec / 60);
            return String.format(resString, objArr);
        } else if (sec >= S_ONSTART_CALLED) {
            resString = resString(R.string.lpr_n_sec_ago);
            objArr = new Object[S_BIND_CALLED];
            objArr[0] = Integer.valueOf(sec);
            return String.format(resString, objArr);
        } else if (sec == S_BIND_CALLED) {
            return resString(R.string.lpr_1_sec_ago);
        } else {
            if (sec == 0) {
                return resString(R.string.lpr_lt_1_sec_ago);
            }
            return BuildConfig.FLAVOR;
        }
    }

    private void show_stats() {
        if (is_active()) {
            ConnectionStats stats = get_connection_stats();
            this.last_pkt_recv_view.setText(render_last_pkt_recv(stats.last_packet_received));
            this.duration_view.setText(OpenVPNClientBase.render_duration(stats.duration));
            this.bytes_in_view.setText(render_bandwidth(stats.bytes_in));
            this.bytes_out_view.setText(render_bandwidth(stats.bytes_out));
        }
    }

    private void clear_stats() {
        this.last_pkt_recv_view.setText(BuildConfig.FLAVOR);
        this.duration_view.setText(BuildConfig.FLAVOR);
        this.bytes_in_view.setText(BuildConfig.FLAVOR);
        this.bytes_out_view.setText(BuildConfig.FLAVOR);
        reset_conn_info();
    }

    private int n_profiles_loaded() {
        ProfileList proflist = profile_list();
        if (proflist != null) {
            return proflist.size();
        }
        return 0;
    }

    private String selected_profile_name() {
        String ret = null;
        ProfileList proflist = profile_list();
        
        if (proflist != null && proflist.size() > 0) {
            ret = proflist.size() == S_BIND_CALLED ? ((Profile) proflist.get(0)).get_name() : SpinUtil.get_spinner_selected_item(profile_spin);
        }
        if (ret == null) {
            return "UNDEFINED_PROFILE";
        }
        return ret;
    }

    private Profile selected_profile() {
        ProfileList proflist = profile_list();
        if (proflist != null) {
            return proflist.get_profile_by_name(selected_profile_name());
        }
        return null;
    }

    private void clear_auth() {
        this.username_edit.setText(BuildConfig.FLAVOR);
        this.pk_password_edit.setText(BuildConfig.FLAVOR);
        this.password_edit.setText(BuildConfig.FLAVOR);
        this.response_edit.setText(BuildConfig.FLAVOR);
    }

    private void ui_setup(boolean active, int flags, String profile_override) {
        boolean orig_active = active;
        boolean autostart = RETAIN_AUTH;
        cancel_ui_reset();
        if (!((UIF_RESET & flags) == 0 && orig_active == this.last_active)) {
            clear_auth();
            if (!(active || this.autostart_profile_name == null)) {
                autostart = true;
                profile_override = this.autostart_profile_name;
                this.autostart_profile_name = null;
            }
            ProfileList proflist = profile_list();
            Profile prof = null;
            if (proflist == null || proflist.size() <= 0) {
                this.profile_group.setVisibility(View.GONE);
            } else {
                ProfileSource ps = ProfileSource.UNDEF;
                
                
                //SpinUtil.show_spinner(this, this.profile_spin, proflist.profile_names());
                
                if (active) {
                    ps = ProfileSource.SERVICE;
                    prof = current_profile();
                }
                if (prof == null && profile_override != null) {
                    ps = ProfileSource.PRIORITY;
                    prof = proflist.get_profile_by_name(profile_override);
                    if (prof == null) {
                        Log.d(TAG, "CLI: profile override not found");
                        autostart = RETAIN_AUTH;
                    }
                }
                /*if (prof == null) {
                    if ((UIF_PROFILE_SETTING_FROM_SPINNER & flags) != 0) {
                        ps = ProfileSource.SPINNER;
                        prof = proflist.get_profile_by_name(SpinUtil.get_spinner_selected_item(this.profile_spin));
                    } else {
                        ps = ProfileSource.PREFERENCES;
                        prof = proflist.get_profile_by_name(this.prefs.get_string("profile"));
                    }
                }*/
                
 else
 {
                    prof = proflist.get_profile_by_name(SpinUtil.get_spinner_selected_item(profile_spin));
                }
                if (prof == null) {
                    ps = ProfileSource.LIST0;
                    prof = (Profile) proflist.get(0);
                }
                if (ps != ProfileSource.PREFERENCES && (UIF_REFLECTED & flags) == 0) {
                    this.prefs.set_string("profile", prof.get_name());
                    gen_ui_reset_event(true);
                }
               /* if (ps != ProfileSource.SPINNER) {
                    SpinUtil.set_spinner_selected_item(this.profile_spin, prof.get_name());
                }*/
                this.profile_group.setVisibility(View.VISIBLE);
                this.profile_spin.setEnabled(!active ? true : RETAIN_AUTH);
                this.profile_edit.setVisibility(active ? View.GONE : View.VISIBLE);
            }
            if (prof != null) {
                if ((UIF_RESET & flags) != 0) {
                    prof.reset_dynamic_challenge();
                }
                EditText focus = null;
                if (!active && (flags & 32) != 0) {
                    this.post_import_help_blurb.setVisibility(View.VISIBLE);
                } else if (active) {
                    this.post_import_help_blurb.setVisibility(View.GONE);
                }
                ProxyList proxy_list = get_proxy_list();
                if (active || proxy_list.size() <= 0) {
                    this.proxy_group.setVisibility(View.GONE);
                } else {
                    SpinUtil.show_spinner(this, this.proxy_spin, proxy_list.get_name_list(true));
                    String name = proxy_list.get_enabled(true);
                    if (name != null) {
                        SpinUtil.set_spinner_selected_item(this.proxy_spin, name);
                    }
                    this.proxy_group.setVisibility(View.VISIBLE);
                }
                if (active || !prof.server_list_defined()) {
                    this.server_group.setVisibility(View.GONE);
                } else {
                    SpinUtil.show_spinner(this, this.server_spin, prof.get_server_list().display_names());
                    String server = this.prefs.get_string_by_profile(prof.get_name(), "server");
                    if (server != null) {
                        SpinUtil.set_spinner_selected_item(this.server_spin, server);
                    }
                    this.server_group.setVisibility(View.VISIBLE);
                }
                if (active) {
                    this.username_group.setVisibility(View.GONE);
                    this.pk_password_group.setVisibility(View.GONE);
                    this.password_group.setVisibility(View.GONE);
                } else {
                    boolean is_pwd_save;
                    String saved_pwd;
                    boolean udef = prof.userlocked_username_defined();
                    boolean autologin = prof.get_autologin();
                    boolean pk_pwd_req = prof.get_private_key_password_required();
                    boolean dynamic_challenge = prof.is_dynamic_challenge();
                    if ((!autologin || (autologin && udef)) && !dynamic_challenge) {
                        if (udef) {
                            this.username_edit.setText(prof.get_userlocked_username());
                            set_enabled(this.username_edit, RETAIN_AUTH);
                        } else {
                            set_enabled(this.username_edit, true);
                            String pref_username = this.prefs.get_string_by_profile(prof.get_name(), "username");
                            if (pref_username != null) {
                                this.username_edit.setText(pref_username);
                            } else if (null == null) {
                                focus = this.username_edit;
                            }
                        }
                        this.username_group.setVisibility(View.VISIBLE);
                    } else {
                        this.username_group.setVisibility(View.GONE);
                    }
                    if (pk_pwd_req) {
                        is_pwd_save = this.prefs.get_boolean_by_profile(prof.get_name(), "pk_password_save", RETAIN_AUTH);
                        saved_pwd = null;
                        this.pk_password_group.setVisibility(View.VISIBLE);
                        this.pk_password_save_checkbox.setChecked(is_pwd_save);
                        if (is_pwd_save) {
                            saved_pwd = this.pwds.get("pk", prof.get_name());
                        }
                        if (saved_pwd != null) {
                            this.pk_password_edit.setText(saved_pwd);
                        } else if (focus == null) {
                            focus = this.pk_password_edit;
                        }
                    } else {
                        this.pk_password_group.setVisibility(View.GONE);
                    }
                    if (autologin || dynamic_challenge) {
                        this.password_group.setVisibility(View.GONE);
                    } else {
                        boolean is_auth_pw_save = prof.get_allow_password_save();
                        is_pwd_save = (is_auth_pw_save && this.prefs.get_boolean_by_profile(prof.get_name(), "auth_password_save", RETAIN_AUTH)) ? true : RETAIN_AUTH;
                        saved_pwd = null;
                        this.password_group.setVisibility(View.VISIBLE);
                        this.password_save_checkbox.setEnabled(is_auth_pw_save);
                        this.password_save_checkbox.setChecked(is_pwd_save);
                        if (is_pwd_save) {
                            saved_pwd = this.pwds.get("auth", prof.get_name());
                        }
                        if (saved_pwd != null) {
                            this.password_edit.setText(saved_pwd);
                        } else if (focus == null) {
                            focus = this.password_edit;
                        }
                    }
                }
                if (active || prof.get_autologin() || !prof.challenge_defined()) {
                    this.cr_group.setVisibility(View.GONE);
                } else {
                    this.cr_group.setVisibility(View.VISIBLE);
                    Challenge chal = prof.get_challenge();
                    this.challenge_view.setText(chal.get_challenge());
                    this.challenge_view.setVisibility(View.VISIBLE);
                    if (chal.get_response_required()) {
                        if (chal.get_echo()) {
                            this.response_edit.setTransformationMethod(SingleLineTransformationMethod.getInstance());
                        } else {
                            this.response_edit.setTransformationMethod(PasswordTransformationMethod.getInstance());
                        }
                        this.response_edit.setVisibility(View.VISIBLE);
                        if (focus == null) {
                            focus = this.response_edit;
                        }
                    } else {
                        this.response_edit.setVisibility(View.GONE);
                    }
                    if (prof.is_dynamic_challenge()) {
                        schedule_ui_reset(prof.get_dynamic_challenge_expire_delay());
                    }
                }
                this.button_group.setVisibility(View.VISIBLE);
               if (orig_active) {
                    this.conn_details_group.setVisibility(View.VISIBLE);
                    this.connect_button.setVisibility(View.GONE);
                    this.disconnect_button.setVisibility(View.VISIBLE);
                } else {
                    this.conn_details_group.setVisibility(View.GONE);
                    this.connect_button.setVisibility(View.VISIBLE);
                    this.disconnect_button.setVisibility(View.GONE);
                }


                if (focus != null) {
                    autostart = RETAIN_AUTH;
                }
                req_focus(focus);
            } else {
                this.post_import_help_blurb.setVisibility(View.GONE);
                this.proxy_group.setVisibility(View.GONE);
                this.server_group.setVisibility(View.GONE);
                this.username_group.setVisibility(View.GONE);
                this.pk_password_group.setVisibility(View.GONE);
                this.password_group.setVisibility(View.GONE);
                this.cr_group.setVisibility(View.GONE);
                this.conn_details_group.setVisibility(View.GONE);
                this.button_group.setVisibility(View.GONE);
                show_status_icon(R.drawable.info);
                show_status(R.string.no_profiles_loaded);
            }
            if (orig_active) {
                schedule_stats();
            } else {
                cancel_stats();
            }
        }
        this.last_active = orig_active;
        if (autostart && !this.last_active) {
            this.finish_on_connect = FinishOnConnect.ENABLED;
            start_connect();
        }
        ConfigUtil cu = new ConfigUtil(this);
        if(cu.isUDP()){
            setStarterButton();
        }
    }
    private void enabledWidgets(boolean enabled)
    {
        if (enabled) {
            hideGraph(true);
            disconnect_button.setVisibility(View.GONE);
            connect_button.setVisibility(View.VISIBLE);
            
        } else {
            hideGraph(false);
            disconnect_button.setVisibility(View.VISIBLE);
            connect_button.setVisibility(View.GONE);
            loadAd();
        }
        //mServerLayout.setEnabled(enabled);
        mNetworkLayout.setEnabled(enabled);
        network_spin.setEnabled(enabled);
        profile_spin.setEnabled(enabled);
        myuser.setEnabled(enabled);
        mypass.setEnabled(enabled);
          // mCustomTweakSw.setEnabled(enabled);
    }

    private void hideGraph(boolean yes)
    {
        findViewById(R.id.graph_layout).setVisibility(yes ? View.GONE : View.VISIBLE);
        // TODO: Implement this method
    }
    private void set_enabled(EditText editText, boolean state) {
        editText.setEnabled(state);
        editText.setFocusable(state);
        editText.setFocusableInTouchMode(state);
    }

    private void raise_file_selection_dialog(int requestCode) {
        switch (requestCode) {
            case S_ONSTART_CALLED /*2*/:
                raise_file_selection_dialog(S_ONSTART_CALLED, R.string.select_profile);
                return;
            case REQUEST_IMPORT_PKCS12 /*3*/:
                raise_file_selection_dialog(REQUEST_IMPORT_PKCS12, R.string.select_pkcs12);
                return;
            default:
                return;
        }
    }

    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (grantResults.length != 0) {
            switch (requestCode) {
                case REQUEST_OFFLINE_UPDATE:
                    if (grantResults.length > 0) {
                        for (int grantResult: grantResults) {
                            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                                showFilePicker();
                            } else {
                                showToast("You need to Grant the permission to use Offline update");
                            }
                        }
                    }
                    return;
                case S_ONSTART_CALLED /*2*/:
                case REQUEST_IMPORT_PKCS12 /*3*/:
                    int i = 0;
                    while (i < grantResults.length) {
                        if (permissions[i].equals("android.permission.READ_EXTERNAL_STORAGE") && grantResults[i] == 0) {
                            raise_file_selection_dialog(requestCode);
                        }
                        i += S_BIND_CALLED;
                    }
                    return;
                default:
                    return;
            }
        }
    }

    private void request_file_selection_dialog(int requestCode) {
        if (ContextCompat.checkSelfPermission(this, "android.permission.READ_EXTERNAL_STORAGE") == 0) {
            raise_file_selection_dialog(requestCode);
            return;
        }
        String[] perms = new String[S_BIND_CALLED];
        perms[0] = "android.permission.READ_EXTERNAL_STORAGE";
        ActivityCompat.requestPermissions(this, perms, requestCode);
    }

    

    

    public void onClick(View v) {
        cancel_ui_reset();
        this.autostart_profile_name = null;
        this.finish_on_connect = FinishOnConnect.DISABLED;
        int viewid = v.getId();
        if (viewid == R.id.connect) {
            status_view.setTextColor(Color.BLACK);
            startInjector();
        }
 else if (viewid == R.id.disconnect)
 {
          ConfigUtil cu = new ConfigUtil(this);
     if (cu.isUDP()) {
         stopUdp();

     } else if (cu.isV2RAY()) {

         stopV2ray();

     } else {
         stopVPN();
     }

        } else if (viewid == R.id.profile_edit || viewid == R.id.proxy_edit) {
            openContextMenu(v);
        } 
    }
    private void stopVPN()
    { 
        status_view.setTextColor(Color.RED);
        show_status("Disconnected");
        stopInjector();
        stopUdp();
        stopV2ray();
        enabledWidgets(true);
        submitDisconnectIntent(true);
    }
    
    

    @Override
    public void onGeneratePayload(String payload)
    {
        
        // TODO: Implement this method
    }
    @Override
    public void onGeneratorClose()
    {
        enableNetworks(true);
        // TODO: Implement this method
    }

    @Override
    public void showToast(String str)
    {
        // TODO: Implement this method
        super.showToast(str);
    }
    
    private void showClearDataDialog()
    {
        AlertDialog.Builder builder = new AlertDialog.Builder(this, R.style.technore_dialog);
        builder.setTitle("Clear Data");
        builder.setMessage("Are you sure you want to Clear App Data?");
        builder.setPositiveButton("Ok", new DialogInterface.OnClickListener() {

                @Override
                public void onClick(DialogInterface p1, int p2)
                {
                    try {
                        // clearing app data
                        if (Build.VERSION_CODES.KITKAT <= Build.VERSION.SDK_INT) {
                            ((ActivityManager)getSystemService(ACTIVITY_SERVICE)).clearApplicationUserData(); // note: it has a return value!
                        } else {
                            String packageName = getApplicationContext().getPackageName();
                            Runtime runtime = Runtime.getRuntime();
                            runtime.exec("pm clear "+packageName);
                        }
                        
                    } catch (Exception e) {
                        e.printStackTrace();
                    } 
                    // TODO: Implement this method
                }


            }).setNegativeButton("Cancel", null).show();
        // TODO: Implement this method
    }
    
    
    private void stopInjector()
    {
        StatisticsGraphData.getStatisticData().getDataTransferStats().stop();
        if (mInjector != null && InjectorService.isRunning) {
            mInjector.stopInjector();
        }
        stopService(new Intent(this, InjectorService.class));
    }
    private void startInjector()
    {
        // startActivity(new Intent(OpenVPNClient.this,LogActivity.class));
        try {
            StatisticsGraphData.getStatisticData().getDataTransferStats().startConnected();
            ConfigUtil config = ConfigUtil.getInstance(this);
            
            JSONObject server = null;
            server = getServer();
            myuser.setText(server.getString("ServerUsername"));
            mypass.setText(server.getString("ServerPassword"));
            
            editor.putString(USERNAME, VPNUtil.decrypt(server.getString("ServerUsername")));
            editor.putString(PASSWORD, VPNUtil.decrypt(server.getString("ServerPassword")));
            editor.apply();

            String serverName = server.getString("Name");
            String sshHost = VPNUtil.decrypt(server.getString("ServerIPHost"));
            String cf = VPNUtil.decrypt(server.getString("ServerCloudFrontHost"));
            config.setServerSelectedName(serverName);
            config.setSSHHost(sshHost);
            config.setSSHPort(server.getString("OpenVPNTCPPort"));
            config.setSSLPort(server.getString("OpenVPNSSLPort"));
            JSONObject payloadJs = (JSONObject) network_spin.getSelectedItem();
            int tunnel_type = payloadJs.getInt("TunnelType");
            config.setTunnelType(tunnel_type);
            if (tunnel_type == ConfigUtil.MODE_V2RAY) {
                config.setUdp(false);
                config.setV2RAY(true);
                startV2ray();
                enabledWidgets(false);
            } else {
                config.setV2RAY(false);
                if (tunnel_type == ConfigUtil.MODE_UDP) {
                    config.setUdp(true);
                    startUDP();
                    enabledWidgets(false);
                } else {
                    config.setUdp(false);
                    if (myPrefs.getBoolean("isCustomSwitchOn", false)) {
                        int i = myPrefs.getInt("selected_custom_mode", 0);
                        if (i == 0) {
                            tunnel_type = ConfigUtil.MODE_SSH_HTTP_PROXY;

                        }
                        if (i == 1) {
                            tunnel_type = ConfigUtil.MODE_SSL_DIRECT;
                        }
                        if (i == 2) {
                            tunnel_type = ConfigUtil.MODE_SSH_DIRECT;
                        }
                    }


                    config.setNetworkSelectedName(payloadJs.getString("Name"));
                    if (payloadJs.has("FrontQuery") && payloadJs.has("BackQuery")) {
                        String front_query = payloadJs.getString("FrontQuery");
                        String back_query = payloadJs.getString("BackQuery");
                        if (front_query.isEmpty() && back_query.isEmpty()) {
                            config.setIsQueryMode(false);
                        } else if (!front_query.isEmpty()) {
                            config.setIsQueryMode(true);
                            config.setFrontQuery(front_query);
                            config.setBackQuery("");
                        } else if (!back_query.isEmpty()) {
                            config.setIsQueryMode(true);
                            config.setBackQuery(back_query);
                            config.setFrontQuery("");
                        }
                    } else {
                        config.setIsQueryMode(false);
                    }
                    if (tunnel_type == ConfigUtil.MODE_SSH_HTTP_PROXY || tunnel_type == ConfigUtil.MODE_SSL_HTTP_PROXY) {
                        if (tunnel_type == ConfigUtil.MODE_SSH_HTTP_PROXY) {
                            if (payloadJs.has("ServerHostDNS")) {
                                if (payloadJs.getString("ServerHostDNS").equals("cf")) {
                                    config.setSSHHost(sshHost);
                                } else if (payloadJs.getString("ServerHostDNS").equals("ws")) {
                                    config.setSSHHost(cf);
                                } else if (payloadJs.getString("ServerHostDNS").equals("http")) {
                                    if (server.has("ServerHTTPHost")) {
                                        if (!server.getString("ServerHTTPHost").isEmpty()) {
                                            config.setSSHHost(VPNUtil.decrypt(server.getString("ServerHTTPHost")));
                                        } else {
                                            config.setSSHHost(sshHost);
                                        }
                                    } else {
                                        config.setSSHHost(sshHost);
                                    }
                                }
                            }
                        }
                        if (tunnel_type == ConfigUtil.MODE_SSL_HTTP_PROXY) {
                            if (payloadJs.has("ServerHostDNS")) {
                                if (payloadJs.getString("ServerHostDNS").equals("cf")) {

                                    config.setSSHHost(sshHost);
                                } else if (payloadJs.getString("ServerHostDNS").equals("ws")) {

                                    config.setSSHHost(cf);
                                } else if (payloadJs.getString("ServerHostDNS").equals("http")) {
                                    if (server.has("ServerHTTPHost")) {
                                        if (!server.getString("ServerHTTPHost").isEmpty()) {
                                            config.setSSHHost(VPNUtil.decrypt(server.getString("ServerHTTPHost")));
                                        } else {
                                            config.setSSHHost(sshHost);
                                        }
                                    } else {
                                        config.setSSHHost(sshHost);
                                    }
                                }
                            }
                        }
                        if (payloadJs.has("ProxySettings")) {
                            JSONObject proxySettings = payloadJs.getJSONObject("ProxySettings");
                            String proxy = VPNUtil.decrypt(proxySettings.getString("Squid"));
                            config.setProxyPort(proxySettings.getString("Port"));
                            if (proxy.contains("Default") || proxy.isEmpty()) {
                                if (payloadJs.has("ServerHostDNS")) {
                                    if (payloadJs.getString("ServerHostDNS").equals("http")) {
                                        if (server.has("ServerHTTPHost")) {
                                            if (!server.getString("ServerHTTPHost").isEmpty()) {
                                                config.setProxy(VPNUtil.decrypt(server.getString("ServerHTTPHost")));
                                            } else {
                                                config.setProxy(sshHost);
                                            }
                                        } else {
                                            config.setProxy(sshHost);
                                        }
                                    }
                                    if (payloadJs.getString("ServerHostDNS").equals("ws")) {
                                        if (server.has("ServerCloudFrontHost")) {
                                            if (!server.getString("ServerCloudFrontHost").isEmpty()) {
                                                config.setProxy(cf);
                                            } else {
                                                config.setProxy(sshHost);
                                            }
                                        } else {
                                            config.setProxy(sshHost);
                                        }
                                    }
                                    if (payloadJs.getString("ServerHostDNS").equals("cf")) {
                                        config.setProxy(sshHost);
                                    }
                                } else {
                                    config.setProxy(sshHost);
                                }
                            } else {
                                config.setProxy(proxy);
                            }
                        } else {
                            config.setProxy(VPNUtil.decrypt(server.getString("ServerIPHost")));
                            config.setProxyPort("8080");
                        }
                    }
                    if (tunnel_type == ConfigUtil.MODE_SSL_DIRECT) {
                        if (payloadJs.has("ServerHostDNS")) {
                            if (payloadJs.getString("ServerHostDNS").equals("cf")) {

                                config.setSSHHost(sshHost);
                            } else if (payloadJs.getString("ServerHostDNS").equals("ws")) {

                                config.setSSHHost(cf);
                            } else if (payloadJs.getString("ServerHostDNS").equals("http")) {
                                if (server.has("ServerHTTPHost")) {
                                    if (!server.getString("ServerHTTPHost").isEmpty()) {
                                        config.setSSHHost(VPNUtil.decrypt(server.getString("ServerHTTPHost")));

                                    } else {

                                        config.setSSHHost(sshHost);
                                    }
                                } else {

                                    config.setSSHHost(sshHost);
                                }
                            }
                        }
                    }
                    if (tunnel_type == ConfigUtil.MODE_SSL_DIRECT_WITH_PAYLOAD) {
                        if (payloadJs.has("ServerHostDNS")) {
                            if (payloadJs.getString("ServerHostDNS").equals("cf")) {

                                config.setSSHHost(sshHost);
                            } else if (payloadJs.getString("ServerHostDNS").equals("ws")) {

                                config.setSSHHost(cf);
                            } else if (payloadJs.getString("ServerHostDNS").equals("http")) {
                                if (server.has("ServerHTTPHost")) {
                                    if (!server.getString("ServerHTTPHost").isEmpty()) {
                                        config.setSSHHost(VPNUtil.decrypt(server.getString("ServerHTTPHost")));

                                    } else {

                                        config.setSSHHost(sshHost);
                                    }
                                } else {

                                    config.setSSHHost(sshHost);
                                }
                            }
                        }
                    }
                    if (tunnel_type == ConfigUtil.MODE_SSL_HTTP_PROXY) {
                        //remote = "remote "+sshHost + " "+server.getString("OpenVPNSSLPort");

                        if (payloadJs.has("CustomSSLPort")) {
                            if (!payloadJs.getString("CustomSSLPort").isEmpty()) {
                                config.setCustomSSLPortEnable(payloadJs.has("CustomSSLPort"));
                                config.setSSLPort(payloadJs.getString("CustomSSLPort"));


                            } else {
                                config.setCustomSSLPortEnable(false);
                                config.setSSLPort(server.getString("OpenVPNSSLPort"));
                            }
                        } else {
                            config.setSSLPort(server.getString("OpenVPNSSLPort"));
                        }
                    } else {
                        config.setCustomSSLPortEnable(false);
                    }
                    if (myPrefs.getBoolean("isCustomSwitchOn", false)) {
                        String c_inject = myPrefs.getString("custom_inject", "");
                        String c_ssl = myPrefs.getString("custom_ssl", "");
                        config.setSni(c_ssl);
                        config.setHTTPayload(c_inject);
                    } else {
                        if (payloadJs.has("SNIHost")) {
                            if (!payloadJs.getString("SNIHost").isEmpty()) {
                                if (payloadJs.has("ServerHostDNS")) {
                                    if (payloadJs.getString("ServerHostDNS").equals("http")) {
                                        if (server.has("ServerHTTPHost")) {
                                            if (!server.getString("ServerHTTPHost").isEmpty()) {
                                                config.setSni(VPNUtil.decrypt(payloadJs.getString("SNIHost")).replace("[host]", server.getString("ServerHTTPHost")).replace("JX", server.getString("ServerHTTPHost")).replace("[cf]", cf).replace("[rlb]", sshHost).replace("[nur]", "ServerHTTPHost"));
                                            } else {
                                                config.setSni(VPNUtil.decrypt(payloadJs.getString("SNIHost")).replace("[host]", sshHost));

                                            }
                                        } else {
                                            config.setSni(VPNUtil.decrypt(payloadJs.getString("SNIHost")).replace("[host]", sshHost));
                                        }
                                    }
                                    if (payloadJs.getString("ServerHostDNS").equals("ws")) {
                                        if (server.has("ServerCloudFrontHost")) {
                                            if (!server.getString("ServerCloudFrontHost").isEmpty()) {
                                                config.setSni(VPNUtil.decrypt(payloadJs.getString("SNIHost")).replace("[host]", cf));

                                            } else {
                                                config.setSni(VPNUtil.decrypt(payloadJs.getString("SNIHost")).replace("[host]", sshHost));

                                            }
                                        } else {
                                            config.setSni(VPNUtil.decrypt(payloadJs.getString("SNIHost")).replace("[host]", sshHost));

                                        }
                                    }
                                    if (payloadJs.getString("ServerHostDNS").equals("cf")) {
                                        config.setSni(VPNUtil.decrypt(payloadJs.getString("SNIHost")).replace("[host]", sshHost));
                                    }
                                } else {
                                    config.setSni(VPNUtil.decrypt(payloadJs.getString("SNIHost")).replace("[host]", sshHost));
                                }

                            } else {
                                config.setSni(payloadJs.getString("SNIHost").replace("[host]", server.getString("ServerHTTPHost")).replace("JX", server.getString("ServerHTTPHost")).replace("[cf]", cf).replace("[rlb]", sshHost).replace("[nur]", "ServerHTTPHost"));
                            }

                        }

                        if (payloadJs.has("Payload")) {
                            if (payloadJs.getString("Payload").isEmpty()) {
                                config.setHTTPayload(payloadJs.getString("Payload").replace("[host]", server.getString("ServerHTTPHost")).replace("JX", server.getString("ServerHTTPHost")).replace("[cf]", cf).replace("[rlb]", config.getSSHHost()).replace("[nur]", "ServerHTTPHost"));
                            } else {
                                config.setHTTPayload(VPNUtil.decrypt(payloadJs.getString("Payload")).replace("[host]", server.getString("ServerHTTPHost")).replace("JX", server.getString("ServerHTTPHost")).replace("[cf]", cf).replace("[rlb]", config.getSSHHost()).replace("[nur]", "ServerHTTPHost"));
                            }
                        }
                    }


                    startService(new Intent(this, InjectorService.class).setAction("START"));

                }
            }
        } catch (Exception e) {
            Toast.makeText(OpenVPNClient.this,e.getMessage(),Toast.LENGTH_SHORT).show();
            //showToast(e.getMessage());
        }
    }

    private void startV2ray() throws JSONException {
        StatisticsGraphData.getStatisticData().getDataTransferStats().startConnected();
        status_view.setText("Getting Started");
        status_view.setTextColor(getResources().getColor(R.color.accent_color));
        progress.setProgressWithAnimation((float) 60);
        if (V2rayController.IsPreparedForConnection(OpenVPNClient.this)) {
            JSONObject payloadJs = (JSONObject) network_spin.getSelectedItem();
            String config = VPNUtil.decrypt(payloadJs.getString("Payload"));
            V2rayController.StartV2ray(getApplicationContext(), "Default", config , null);
        } else {
            prepareForConnection();
        }
    }
    private JSONObject getNetworkSelectedJson() throws JSONException
    {
        for (int i = 0; i < listNetwork.size(); i++) {
            if (listNetwork.get(i).getString("Name").equals(myPrefs.getString(SELECTED_NETWORK, ""))) {
                return  listNetwork.get(i);
            }
        }

        return listNetwork.get(0);
        // TODO: Implement this method
        
    }

    private void showLog()
    {
        startActivity(new Intent(this, LogActivity.class));
        // TODO: Implement this method
    }

    private JSONObject getServer() throws JSONException
    {
        JSONArray array = getServersArray();
        for (int i = 0; i < array.length(); i++) {
            JSONObject server = array.getJSONObject(i);
            if (server.getString("Name").equals(SpinUtil.get_spinner_selected_item(profile_spin))) {
                return server;
            }
        }
        // TODO: Implement this method
        return null;
    }

    private void showExpireDate()
    {
        String format = "https://abirwolfvipvpn.xyz/api/android/device?username=%s&device_id=%s&device_model=%s";
       String user = myuser.getText().toString();
       String pass = mypass.getText().toString();

        if (user.isEmpty() || pass.isEmpty()) {
        //if (user.isEmpty()) {
            return;
        }

        String model = Build.MODEL;
        String id = getHWID();

        String jsonUrl = String.format(format, user, pass, id, model);
        //String jsonUrl = String.format(format, user, id, model);

        //((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setText(jsonUrl);
        RequestQueue requestQueue = Volley.newRequestQueue(this);
        StringRequest req = new StringRequest(jsonUrl,
            new Response.Listener<String>() {
                @Override
                public void onResponse(String response) {

                    try {
                        //showToast(response);
                        JSONObject js = new JSONObject(response);
                        if (js.getString("device_match").equals("none")) {
                            stopVPN();
                            showAuthFailedDialog();
                            
                            return;
                        }
                        if (js.getString("device_match").equals("false")) {
                            showDeviceIdNotMatch();
                            return;
                        }
                        onExpireDate(js.getString("expiry"));
                    } catch (Exception e) {
                        //onError(e.getClass().getSimpleName() + ": " +e.getMessage());
                    }
                }
            },   new Response.ErrorListener() {
                @Override
                public void onErrorResponse(VolleyError error) {
                    onError("Expire Date: "+ error.getMessage());
                }

            });

        requestQueue.add(req);


        // TODO: Implement this method
    }
    public static String getHWID() {
        return md5(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(new StringBuffer().append(Build.SERIAL).append(Build.BOARD.length() % 5).toString()).append(Build.BRAND.length() % 5).toString()).append(Build.DEVICE.length() % 5).toString()).append(Build.MANUFACTURER.length() % 5).toString()).append(Build.MODEL.length() % 5).toString()).append(Build.PRODUCT.length() % 5).toString()).append(Build.HARDWARE).toString()).toUpperCase(Locale.getDefault());
    }

    public static final String md5(String str) {
        try {
            MessageDigest instance = MessageDigest.getInstance("MD5");
            instance.update(str.getBytes());
            byte[] digest = instance.digest();
            StringBuilder stringBuilder = new StringBuilder();
            for (byte b : digest) {
                String toHexString = Integer.toHexString(b & 255);
                while (toHexString.length() < 2) {
                    toHexString = new StringBuffer().append("0").append(toHexString).toString();
                }
                stringBuilder.append(toHexString);
            }
            return stringBuilder.toString();
        } catch (NoSuchAlgorithmException e) {
            return null;
        }
    }
    void showAuthFailedDialog()
    {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Authentication failed!");
        builder.setMessage("Wrong username or passoword!, Please recheck your account");
        builder.setPositiveButton("Reset Account", new DialogInterface.OnClickListener() {

                @Override
                public void onClick(DialogInterface p1, int p2)
                {
                   myuser.setText("");
                   mypass.setText("");
                   editor.putString(USERNAME,"").apply();
                   editor.putString(PASSWORD,"").apply();
                    // TODO: Implement this method
                }


            });
        builder.show();
    }
    void showDeviceIdNotMatch()
    {
        stopVPN();
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Warning!");
        builder.setMessage("Account is used in another device, Please recheck your account");
        builder.setPositiveButton("Reset Account", new DialogInterface.OnClickListener() {

                @Override
                public void onClick(DialogInterface p1, int p2)
                {
                    myuser.setText("");
                    mypass.setText("");
                    editor.putString(USERNAME,"").apply();
                    editor.putString(PASSWORD,"").apply();
                    // TODO: Implement this method
                }
                
            
        });
        builder.show();
    }
    @Override
    public void onExpireDate(String expiry)
    {
        TextView mExpireDate = (TextView)findViewById(R.id.expire_date);
        if (mExpireDate == null) {
            return;
        }
        if (expiry.equals("none")) {
            mExpireDate.setText("Validity: none");
        } else {
            mExpireDate.setText(getDaysLeft(expiry));
        }
        // TODO: Implement this method
    }

    @Override
    public void onDeviceNotMatch(String message)
    {
        stopVPN();

        //Snackbar.make(connect_button, message, Snackbar.LENGTH_LONG).show();
        // TODO: Implement this method
    }
    private String getDaysLeft(String thatDate) {
		if (thatDate.contains(" ")) {
			thatDate = thatDate.split(" ")[0];
		}
		String[] split = thatDate.split("-");
		Calendar instance = Calendar.getInstance();
		instance.set(Integer.valueOf(split[0]).intValue(), Integer.valueOf(split[1]).intValue() - 1, Integer.valueOf(split[2]).intValue());
		return String.format("Validity: %s Days Left", new Object[]{(instance.getTimeInMillis() - Calendar.getInstance().getTimeInMillis()) / ((long) 86400000)});
    }

    @Override
    public void onAuthFailed(String message)
    {
        stopVPN();
        status_view.setTextColor(Color.RED);
        status_view.setText("Invalid Account!");
        //Snackbar.make(connect_button, "Invalid Account!", Snackbar.LENGTH_LONG).show();
        // TODO: Implement this method
    }
    @Override
    public void onError(String error)
    {
        //showExpireDate(); 
        //Snackbar.make(connect_button, error, Snackbar.LENGTH_LONG).show();
        // TODO: Implement this method
    }
    @Override
    public void startOpenVPN()
    {
        start_connect();
        // TODO: Implement this method
        super.startOpenVPN();
    }
    private void start_connect() {
        cancel_ui_reset();
        Intent intent = VpnService.prepare(this);
        if (intent != null) {
            try {
                Log.d(TAG, "CLI: requesting VPN actor rights");
                startActivityForResult(intent, S_BIND_CALLED);
                return;
            } catch (ActivityNotFoundException e) {
                Log.e(TAG, "CLI: requesting VPN actor rights failed", e);
                ok_dialog(resString(R.string.vpn_permission_dialog_missing_title), resString(R.string.vpn_permission_dialog_missing_text));
                return;
            }
        }
        Log.d(TAG, "CLI: app is already authorized as VPN actor");
        resolve_epki_alias_then_connect();
    }

    public boolean onTouch(View v, MotionEvent event) {
        boolean new_expand_stats = RETAIN_AUTH;
        if (v.getId() != R.id.conn_details_boxed || event.getAction() != 0) {
            return RETAIN_AUTH;
        }
        if (!this.prefs.get_boolean("expand_stats", RETAIN_AUTH)) {
            new_expand_stats = true;
        }
        this.prefs.set_boolean("expand_stats", new_expand_stats);
        set_visibility_stats_expansion_group();
        return true;
    }

    public void onItemSelected(AdapterView<?> parent, View v, int position, long id) {
        cancel_ui_reset();
        int viewid = parent.getId();
        if (viewid == R.id.profile) {
            showInterstitial();
            ui_setup(is_active(), 327680, null);
            try {
                String server_name = listProfiles.get(position).getString("Name");
                editor.putString(SELECTED_PROFILE, server_name).apply();
                editor.putInt("MyProfile", position).apply();
            } catch (Exception e) {

            }
        } else if (viewid == R.id.proxy) {
            ProxyList proxy_list = get_proxy_list();
            if (proxy_list != null) {
                proxy_list.set_enabled(SpinUtil.get_spinner_list_item(this.proxy_spin, position));
                proxy_list.save();
                gen_ui_reset_event(true);
            }
        } else if (viewid == R.id.server) {
            String server = SpinUtil.get_spinner_list_item(this.server_spin, position);
            this.prefs.set_string_by_profile(SpinUtil.get_spinner_selected_item(this.profile_spin), "server", server);
            gen_ui_reset_event(true);
        } 
    }

    public void onNothingSelected(AdapterView<?> adapterView) {
    }

    private void menu_add(ContextMenu menu, int id, boolean enabled, String menu_key) {
        MenuItem item = menu.add(0, id, 0, id).setEnabled(enabled);
        if (menu_key != null) {
            item.setIntent(new Intent().putExtra("net.openvpn.openvpn.MENU_KEY", menu_key));
        }
    }

    private String get_menu_key(MenuItem item) {
        if (item != null) {
            Intent intent = item.getIntent();
            if (intent != null) {
                return intent.getStringExtra("net.openvpn.openvpn.MENU_KEY");
            }
        }
        return null;
    }

    public void onCreateContextMenu(ContextMenu menu, View v, ContextMenuInfo menuInfo) {
        /*boolean z = RETAIN_AUTH;
        Log.d(TAG, "CLI: onCreateContextMenu");
        super.onCreateContextMenu(menu, v, menuInfo);
        int viewid = v.getId();
        if (!is_active() && (viewid == R.id.profile || viewid == R.id.profile_edit)) {
            Profile prof = selected_profile();
            if (prof != null) {
                String profile_name = prof.get_name();
                menu.setHeaderTitle(profile_name);
                if (SpinUtil.get_spinner_count(this.profile_spin) > S_BIND_CALLED) {
                    z = true;
                }
                menu_add(menu, R.string.profile_context_menu_change_profile, z, null);
                menu_add(menu, R.string.profile_context_menu_create_shortcut, true, profile_name);
                menu_add(menu, R.string.profile_context_menu_delete, prof.is_deleteable(), profile_name);
                menu_add(menu, R.string.profile_context_menu_rename, prof.is_renameable(), profile_name);
                menu_add(menu, R.string.profile_context_forget_creds, true, profile_name);
            } else {
                menu.setHeaderTitle(R.string.profile_context_none_selected);
            }
            menu_add(menu, R.string.profile_context_cancel, true, null);
        } else if (!is_active()) {
            if (viewid == R.id.proxy || viewid == R.id.proxy_edit) {
                ProxyList proxy_list = get_proxy_list();
                if (proxy_list != null) {
                    String proxy_name = proxy_list.get_enabled(true);
                    boolean is_none = proxy_list.is_none(proxy_name);
                    menu.setHeaderTitle(proxy_name);
                    menu_add(menu, R.string.proxy_context_change_proxy, SpinUtil.get_spinner_count(this.proxy_spin) > S_BIND_CALLED ? true : RETAIN_AUTH, null);
                    menu_add(menu, R.string.proxy_context_edit, !is_none ? true : RETAIN_AUTH, proxy_name);
                    if (!is_none) {
                        z = true;
                    }
                    menu_add(menu, R.string.proxy_context_delete, z, proxy_name);
                    menu_add(menu, R.string.proxy_context_forget_creds, proxy_list.has_saved_creds(proxy_name), proxy_name);
                } else {
                    menu.setHeaderTitle(R.string.proxy_context_none_selected);
                }
                menu_add(menu, R.string.proxy_context_cancel, true, null);
            }
        }*/
    }

    public boolean onContextItemSelected(MenuItem item) {
        Log.d(TAG, "CLI: onContextItemSelected");
        String prof_name;
        String proxy_name;
        switch (item.getItemId()) {
            case R.string.profile_context_cancel /*2131034278*/:
            case R.string.proxy_context_cancel /*2131034308*/:
                return true;
            case R.string.profile_context_forget_creds /*2131034279*/:
                ProfileList proflist = profile_list();
                if (proflist == null) {
                    return true;
                }
                Profile prof = proflist.get_profile_by_name(get_menu_key(item));
                if (prof == null) {
                    return true;
                }
                prof_name = prof.get_name();
                this.pwds.remove("pk", prof_name);
                this.pwds.remove("auth", prof_name);
                prof.forget_cert();
                ui_setup(is_active(), UIF_RESET, null);
                return true;
            case R.string.profile_context_menu_change_profile /*2131034280*/:
                this.profile_spin.performClick();
                return true;
            case R.string.profile_context_menu_create_shortcut /*2131034281*/:
                prof_name = get_menu_key(item);
                if (prof_name == null) {
                    return true;
                }
                launch_create_profile_shortcut_dialog(prof_name);
                return true;
            case R.string.profile_context_menu_delete /*2131034282*/:
                prof_name = get_menu_key(item);
                if (prof_name == null) {
                    return true;
                }
                submitDeleteProfileIntentWithConfirm(prof_name);
                return true;
            case R.string.profile_context_menu_rename /*2131034283*/:
                prof_name = get_menu_key(item);
                if (prof_name == null) {
                    return true;
                }
                launch_rename_profile_dialog(prof_name);
                return true;
            case R.string.proxy_context_change_proxy /*2131034309*/:
                this.proxy_spin.performClick();
                return true;
            case R.string.proxy_context_delete /*2131034310*/:
                delete_proxy_with_confirm(get_menu_key(item));
                return true;
            
            case R.string.proxy_context_forget_creds /*2131034313*/:
                proxy_name = get_menu_key(item);
                ProxyList proxy_list = get_proxy_list();
                if (proxy_list == null) {
                    return true;
                }
                proxy_list.forget_creds(proxy_name);
                proxy_list.save();
                return true;
            default:
                return RETAIN_AUTH;
        }
    }

    private void launch_create_profile_shortcut_dialog(final String prof_name) {
        View view = getLayoutInflater().inflate(R.layout.create_shortcut_dialog, null);
        final EditText name_field = (EditText) view.findViewById(R.id.shortcut_name);
        name_field.setText(prof_name);
        name_field.selectAll();
        DialogInterface.OnClickListener dialogClickListener = new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface dialog, int which) {
                switch (which) {
                    case -1:
                        OpenVPNClient.this.createConnectShortcut(prof_name, name_field.getText().toString());
                        return;
                    default:
                        return;
                }
            }
        };
        new Builder(this).setTitle(R.string.create_shortcut_title).setView(view).setPositiveButton(R.string.create_shortcut_yes, dialogClickListener).setNegativeButton(R.string.create_shortcut_cancel, dialogClickListener).show();
    }

    private void launch_rename_profile_dialog(final String orig_prof_name) {
        View view = getLayoutInflater().inflate(R.layout.rename_profile_dialog, null);
        final EditText name_field = (EditText) view.findViewById(R.id.rename_profile_name);
        name_field.setText(orig_prof_name);
        name_field.selectAll();
        DialogInterface.OnClickListener dialogClickListener = new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface dialog, int which) {
                switch (which) {
                    case -1:
                        OpenVPNClient.this.submitRenameProfileIntent(orig_prof_name, name_field.getText().toString());
                        return;
                    default:
                        return;
                }
            }
        };
        new Builder(this).setTitle(R.string.rename_profile_title).setView(view).setPositiveButton(R.string.rename_profile_yes, dialogClickListener).setNegativeButton(R.string.rename_profile_cancel, dialogClickListener).show();
    }

    private void delete_proxy_with_confirm(final String proxy_name) {
        final ProxyList proxy_list = get_proxy_list();
        DialogInterface.OnClickListener dialogClickListener = new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface dialog, int which) {
                switch (which) {
                    case -1:
                        if (proxy_list != null) {
                            proxy_list.remove(proxy_name);
                            proxy_list.save();
                            OpenVPNClient.this.gen_ui_reset_event(OpenVPNClient.RETAIN_AUTH);
                            return;
                        }
                        return;
                    default:
                        return;
                }
            }
        };
        new Builder(this).setTitle(R.string.proxy_delete_confirm_title).setMessage(proxy_name).setPositiveButton(R.string.proxy_delete_confirm_yes, dialogClickListener).setNegativeButton(R.string.proxy_delete_confirm_cancel, dialogClickListener).show();
    }

    

    public PendingIntent get_configure_intent(int requestCode) {
        int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? PendingIntent.FLAG_MUTABLE | 268435456 : 268435456;
        return PendingIntent.getActivity(this, requestCode, getIntent(), flags);
    }

    private void resolve_epki_alias_then_connect() {
        resolveExternalPkiAlias(selected_profile(), new EpkiPost() {
            public void post_dispatch(String alias) {
                OpenVPNClient.this.do_connect(alias);
            }
        });
    }

    private void do_connect(String epki_alias) {
        String app_name = "net.openvpn.connect.android";
        String proxy_name = null;
        String server = null;
        String username = VPNUtil.decrypt(myuser.getText().toString());
        String password = VPNUtil.decrypt(mypass.getText().toString());
        String pk_password = null;
        String response = null;
        boolean is_auth_pwd_save = RETAIN_AUTH;
        String profile_name = selected_profile_name();
        if (this.proxy_group.getVisibility() == View.VISIBLE) {
            ProxyList proxy_list = get_proxy_list();
            if (proxy_list != null) {
                proxy_name = proxy_list.get_enabled(RETAIN_AUTH);
            }
        }
        if (this.server_group.getVisibility() == View.VISIBLE) {
            server = SpinUtil.get_spinner_selected_item(this.server_spin);
        }
        
        if (this.pk_password_group.getVisibility() == View.VISIBLE) {
            pk_password = this.pk_password_edit.getText().toString();
            boolean is_pk_pwd_save = this.pk_password_save_checkbox.isChecked();
            this.prefs.set_boolean_by_profile(profile_name, "pk_password_save", is_pk_pwd_save);
            if (is_pk_pwd_save) {
                this.pwds.set("pk", profile_name, pk_password);
            } else {
                this.pwds.remove("pk", profile_name);
            }
        }
        
        if (this.cr_group.getVisibility() == View.VISIBLE) {
            response = this.response_edit.getText().toString();
        }
        clear_auth();
        String vpn_proto = this.prefs.get_string("vpn_proto");
        String ipv6 = this.prefs.get_string("ipv6");
        String conn_timeout = this.prefs.get_string("conn_timeout");
        String compression_mode = this.prefs.get_string("compression_mode");
        clear_stats();
        
        submitConnectIntent(profile_name, server, vpn_proto, ipv6, conn_timeout, username, password, is_auth_pwd_save, pk_password, response, epki_alias, compression_mode, proxy_name, null, null, true, get_gui_version(app_name));
    }

    
    private void import_profile(String path) {
        submitImportProfileViaPathIntent(path);
    }

    protected void onActivityResult(int request, int result, Intent data) {
        String str = TAG;
        Object[] objArr = new Object[S_ONSTART_CALLED];
        objArr[0] = Integer.valueOf(request);
        objArr[S_BIND_CALLED] = Integer.valueOf(result);
        Log.d(str, String.format("CLI: onActivityResult request=%d result=%d", objArr));
        String path;
        
        switch (request) {
            case 0101:
                TunnelManagerHelper.startSocksHttp(this);
                break;
            case SelectNetworkActivity.SELECT_NETWORK_CODE:
                if (RESULT_OK == result) {
                    setSelectedNetworkInfo();
                }
                break;
            case S_BIND_CALLED /*1*/:
                if (result == -1) {
                    resolve_epki_alias_then_connect();
                    return;
                } else if (result != 0) {
                    return;
                } else {
                    if (this.finish_on_connect == FinishOnConnect.ENABLED) {
                        finish();
                        return;
                    } else if (this.finish_on_connect == FinishOnConnect.ENABLED_ACROSS_ONSTART) {
                        this.finish_on_connect = FinishOnConnect.ENABLED;
                        start_connect();
                        return;
                    } else {
                        return;
                    }
                }
            case S_ONSTART_CALLED /*2*/:
                if (result == -1) {
                    path = data.getStringExtra(FileDialog.RESULT_PATH);
                    str = TAG;
                    objArr = new Object[S_BIND_CALLED];
                    objArr[0] = path;
                    Log.d(str, String.format("CLI: IMPORT_PROFILE: %s", objArr));
                    import_config(path);
                    return;
                }
                return;
            case REQUEST_IMPORT_PKCS12 /*3*/:
                if (result == -1) {
                    path = data.getStringExtra(FileDialog.RESULT_PATH);
                    str = TAG;
                    objArr = new Object[S_BIND_CALLED];
                    objArr[0] = path;
                    Log.d(str, String.format("CLI: IMPORT_PKCS12: %s", objArr));
                    import_pkcs12(path);
                    return;
                }
                return;
            default:
                super.onActivityResult(request, result, data);
                return;
        }
    }

    private void import_config(String path)
    {
        try {
            File file = new File(path);
            if (file.getPath().endsWith(".ovpn")) {
                ConfigParser parser = new ConfigParser();
                parser.parseConfig(new InputStreamReader(new FileInputStream(path)));
                VpnProfile vp = parser.convertProfile();
                vp.mName = file.getName();
                if (vp.mConnections[0].mUseCustomConfig) {
                    String proxy = "http-proxy-retry 1\nhttp-proxy 127.0.0.1 8989";
                    vp.mConnections[0].mCustomConfiguration = proxy;
                }
                String file_name = vp.mName;
                String vp_content = String.format("imported\n%s", vp.getConfigFile(this, false));
                if (getOpenVPNService() != null) {
                    getOpenVPNService().addProfile(file_name, vp_content);
                }
                showToast("Import Success!");
            }
        } catch (Exception e) {
            showToast("Import Profile Error: " + e.getMessage());
        }
        // TODO: Implement this method
    }

    private TextView last_visible_edittext() {
        for (int i = 0; i < this.textgroups.length; i += S_BIND_CALLED) {
            if (this.textgroups[i].getVisibility() == View.VISIBLE) {
                return this.textviews[i];
            }
        }
        return null;
    }

    public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
       /* if (v != last_visible_edittext()) {
            return RETAIN_AUTH;
        }
        if (action_enter(actionId, event) && this.connect_button.getVisibility() == 0) {
            onClick(this.connect_button);
        }*/
        return true;
    }

    private void req_focus(EditText editText) {
        /*boolean auto_keyboard = this.prefs.get_boolean("auto_keyboard", RETAIN_AUTH);
        if (editText != null) {
            editText.requestFocus();
            if (auto_keyboard) {
                raise_keyboard(editText);
                return;
            }
            return;
        }
        this.main_scroll_view.requestFocus();
        if (auto_keyboard) {
            dismiss_keyboard();
        }*/
    }

    private void raise_keyboard(EditText editText) {
        /*InputMethodManager mgr = (InputMethodManager) getSystemService("input_method");
        if (mgr != null) {
            mgr.showSoftInput(editText, S_BIND_CALLED);
        }*/
    }

    private void dismiss_keyboard() {
       /* InputMethodManager mgr = (InputMethodManager) getSystemService("input_method");
        if (mgr != null) {
            TextView[] textViewArr = this.textviews;
            int length = textViewArr.length;
            for (int i = 0; i < length; i += S_BIND_CALLED) {
                mgr.hideSoftInputFromWindow(textViewArr[i].getWindowToken(), 0);
            }
        }*/
    }

    private void load_ui_elements() {
        this.main_scroll_view = (ScrollView) findViewById(R.id.main_scroll_view);
        this.post_import_help_blurb = findViewById(R.id.post_import_help_blurb);
        this.profile_group = findViewById(R.id.profile_group);
        this.proxy_group = findViewById(R.id.proxy_group);
        this.server_group = findViewById(R.id.server_group);
        this.username_group = findViewById(R.id.username_group);
        this.password_group = findViewById(R.id.password_group);
        this.pk_password_group = findViewById(R.id.pk_password_group);
        this.cr_group = findViewById(R.id.cr_group);
        this.conn_details_group = findViewById(R.id.conn_details_group);
        this.stats_group = findViewById(R.id.stats_group);
        this.stats_expansion_group = findViewById(R.id.stats_expansion_group);
        this.info_group = findViewById(R.id.info_group);
        this.button_group = findViewById(R.id.button_group);
        this.profile_spin = (Spinner) findViewById(R.id.profile);
        this.profile_edit = (ImageButton) findViewById(R.id.profile_edit);
        this.proxy_spin = (Spinner) findViewById(R.id.proxy);
        this.proxy_edit = (ImageButton) findViewById(R.id.proxy_edit);
        this.server_spin = (Spinner) findViewById(R.id.server);
        this.challenge_view = (TextView) findViewById(R.id.challenge);
        this.username_edit = (EditText) findViewById(R.id.username);
        this.password_edit = (EditText) findViewById(R.id.password);
        this.pk_password_edit = (EditText) findViewById(R.id.pk_password);
        this.response_edit = (EditText) findViewById(R.id.response);
        this.password_save_checkbox = (CheckBox) findViewById(R.id.password_save);
        this.pk_password_save_checkbox = (CheckBox) findViewById(R.id.pk_password_save);
        this.status_view = (TextView) findViewById(R.id.status);
        this.status_icon_view = (ImageView) findViewById(R.id.status_icon);
        this.progress_bar = (ProgressBar) findViewById(R.id.progress);
        this.connect_button = (Button) findViewById(R.id.connect);
        this.disconnect_button = (Button) findViewById(R.id.disconnect);
        this.details_more_less = (TextView) findViewById(R.id.details_more_less);
        this.last_pkt_recv_view = (TextView) findViewById(R.id.last_pkt_recv);
        this.duration_view = (TextView) findViewById(R.id.duration);
        this.bytes_in_view = (TextView) findViewById(R.id.bytes_in);
        this.bytes_out_view = (TextView) findViewById(R.id.bytes_out);
        this.connect_button.setOnClickListener(this);
        this.disconnect_button.setOnClickListener(this);
        this.profile_spin.setOnItemSelectedListener(this);
        this.proxy_spin.setOnItemSelectedListener(this);
        this.server_spin.setOnItemSelectedListener(this);
        registerForContextMenu(this.profile_spin);
        registerForContextMenu(this.proxy_spin);
        findViewById(R.id.conn_details_boxed).setOnTouchListener(this);
        this.profile_edit.setOnClickListener(this);
        registerForContextMenu(this.profile_edit);
        this.proxy_edit.setOnClickListener(this);
        registerForContextMenu(this.proxy_edit);
        this.username_edit.setOnEditorActionListener(this);
        this.password_edit.setOnEditorActionListener(this);
        this.pk_password_edit.setOnEditorActionListener(this);
        this.response_edit.setOnEditorActionListener(this);
        this.textgroups = new View[]{this.cr_group, this.password_group, this.pk_password_group, this.username_group};
        this.textviews = new EditText[]{this.response_edit, this.password_edit, this.pk_password_edit, this.username_edit};
    }

    public void setBottomLayout(){
        LinearLayout updatebtn = (LinearLayout) findViewById(R.id.b_update);
        LinearLayout tweaksbtn = (LinearLayout) findViewById(R.id.b_tweaks);
        LinearLayout exitbtn = (LinearLayout) findViewById(R.id.b_exit);

        updatebtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                //startActivity(new Intent(OpenVPNClient.this,LogActivity.class));
                showUpdateDialog();
            }
        });

        tweaksbtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                showCustomTweakDialog();
            }
        });
        exitbtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {

                AlertDialog.Builder ab = new AlertDialog.Builder(OpenVPNClient.this);
                ab.setTitle("About");
                ab.setIcon(R.drawable.ic_app_icona);
                ab.setMessage("A tool to bypass network restrictions & provide anonymousity\n\nRemodified by Kalyfex-Build");
                ab.setNeutralButton("OK", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {

                    }
                });
                ab.show();
            }
        });
    }

    public void showNotice(){
        String noticeUrl = "https://abirwolfvipvpn.xyz/api/app?json=9e6149ac410a9ff30e6a";
        StringRequest req = new StringRequest(noticeUrl,
                new Response.Listener<String>() {
                    @Override
                    public void onResponse(String response) {
                        if(!response.isEmpty()){
                            TextView noticetext = (TextView) findViewById(R.id.notice_text);
                            noticetext.setText(response);
                        }
                    }
                },   new Response.ErrorListener() {
            @Override
            public void onErrorResponse(VolleyError error) {
               // onError("Expire Date: "+ error.getMessage());
            }

        });
        RequestQueue requestQueue = Volley.newRequestQueue(this);
        requestQueue.add(req);
    }

    public void startUDP(){
        try {
            TextView subtitle = findViewById(R.id.status);
            subtitle.setText("UDP Connecting...");
            ConfigUtil config = ConfigUtil.getInstance(this);
            JSONObject payloadJs = (JSONObject) network_spin.getSelectedItem();
            config.setUDPConfig(VPNUtil.decrypt(payloadJs.getString("Payload")).replace("auth_xxx", USERNAME+":"+PASSWORD));
            //config.setUDPConfig(VPNUtil.decrypt(payloadJs.getString("Payload")).replace("auth_xxx",myuser.getText().toString()+":"+mypass.getText().toString()));
            launchVPN();
        } catch (Exception e) {
            Toast.makeText(OpenVPNClient.this, e.toString(), Toast.LENGTH_LONG).show();
        }
    }
    public void stopUdp(){
        TextView subtitle = findViewById(R.id.status);
        subtitle.setText("Disconnected");
        TunnelManagerHelper.stopSocksHttp(OpenVPNClient.this);
        //stopService(new Intent(this, SocksDNSService.class));
    }
    private void launchVPN() {
        Intent intent = VpnService.prepare(this);
        if (intent != null) {
            SkStatus.updateStateString("USER_VPN_PERMISSION", "", R.string.state_user_vpn_permission,
                    ConnectionStatus.LEVEL_WAITING_FOR_USER_INPUT);
            // Start the query
            try {
                startActivityForResult(intent, 0101);
            } catch (ActivityNotFoundException ane) {
                // Shame on you Sony! At least one user reported that
                // an official Sony Xperia Arc S image triggers this exception
                SkStatus.logError(R.string.no_vpn_support_image);

            }
        } else {
            onActivityResult(0101, Activity.RESULT_OK, null);
        }

    }
}
