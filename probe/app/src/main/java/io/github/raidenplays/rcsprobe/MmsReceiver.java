package io.github.raidenplays.rcsprobe;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Android requires this of a default texting app. Picture messages are not handled. */
public class MmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) { }
}
