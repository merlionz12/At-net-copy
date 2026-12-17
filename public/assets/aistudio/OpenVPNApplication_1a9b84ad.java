package net.openvpn.openvpn;

import android.app.Application;
import android.content.Context;

public class OpenVPNApplication extends Application {
    public static Context context;

    public void onCreate() {
		TopExceptionHandler.init(this);
        super.onCreate();
        context = getApplicationContext();
    }

    public static String resString(int res_id) {
        return context.getString(res_id);
    }
}
