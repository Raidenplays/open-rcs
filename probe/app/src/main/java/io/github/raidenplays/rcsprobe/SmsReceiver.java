package io.github.raidenplays.rcsprobe;

import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

/** While this is the default texting app, saves arriving texts so none are lost. */
public class SmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_DELIVER_ACTION.equals(intent.getAction())) return;
        SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (parts == null || parts.length == 0 || parts[0] == null) return;
        StringBuilder body = new StringBuilder();
        for (SmsMessage part : parts) {
            if (part != null && part.getDisplayMessageBody() != null) {
                body.append(part.getDisplayMessageBody());
            }
        }
        ContentValues v = new ContentValues();
        v.put(Telephony.Sms.ADDRESS, parts[0].getDisplayOriginatingAddress());
        v.put(Telephony.Sms.BODY, body.toString());
        v.put(Telephony.Sms.DATE, System.currentTimeMillis());
        v.put(Telephony.Sms.DATE_SENT, parts[0].getTimestampMillis());
        v.put(Telephony.Sms.READ, 0);
        v.put(Telephony.Sms.SEEN, 0);
        int sub = intent.getIntExtra("subscription", -1);
        if (sub >= 0) v.put(Telephony.Sms.SUBSCRIPTION_ID, sub);
        context.getContentResolver().insert(Telephony.Sms.Inbox.CONTENT_URI, v);
    }
}
