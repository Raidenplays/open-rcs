package io.github.raidenplays.rcsprobe;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** Android requires this of a default texting app. It never sends anything. */
public class RespondService extends Service {
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        stopSelf(startId);
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
