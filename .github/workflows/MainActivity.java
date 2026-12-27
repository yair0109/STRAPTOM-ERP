package com.straptom.erp;

import android.app.Notification;
import android.app.RemoteInput;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import com.getcapacitor.*;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends BridgeActivity {
  @Override
  protected void onCreate(Bundle b) {
    registerPlugin(BotPlugin.class);
    super.onCreate(b);
  }

  @CapacitorPlugin(name = "Bot")
  public static class BotPlugin extends Plugin {
    @PluginMethod
    public void save(PluginCall call) {
      getContext().getSharedPreferences("bot", 0).edit().putString("cfg", call.getString("cfg", "{}")).apply();
      call.resolve();
    }

    @PluginMethod
    public void status(PluginCall call) {
      String s = Settings.Secure.getString(getContext().getContentResolver(), "enabled_notification_listeners");
      JSObject r = new JSObject();
      r.put("access", s != null && s.contains(getContext().getPackageName()));
      call.resolve(r);
    }

    @PluginMethod
    public void openSettings(PluginCall call) {
      getActivity().startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
      call.resolve();
    }
  }

  public static class BotService extends NotificationListenerService {
    private final Map<String, Long> times = new HashMap<>();
    private final Map<String, String> sent = new HashMap<>();

    private static String plain(String s) {
      return Normalizer.normalize(s.toLowerCase(), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
      String app = sbn.getPackageName();
      if (!app.equals("com.whatsapp") && !app.equals("com.whatsapp.w4b")) return;
      Notification n = sbn.getNotification();
      if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || n.actions == null) return;
      if (n.extras.getBoolean("android.isGroupConversation")) return;
      CharSequence text = n.extras.getCharSequence(Notification.EXTRA_TEXT);
      if (text == null) return;
      try {
        JSONObject cfg = new JSONObject(getSharedPreferences("bot", 0).getString("cfg", "{}"));
        if (!cfg.optBoolean("on")) return;
        String chat = sbn.getKey();
        if (sent.containsKey(chat) && sent.get(chat).startsWith(text.toString())) return;

        String msg = plain(text.toString()), reply = null;
        JSONArray rules = cfg.optJSONArray("rules");
        for (int i = 0; rules != null && reply == null && i < rules.length(); i++) {
          JSONObject rule = rules.getJSONObject(i);
          for (String k : plain(rule.optString("keys")).split(",")) {
            if (!k.trim().isEmpty() && msg.contains(k.trim())) reply = rule.optString("text");
          }
        }
        long wait = 300000L;
        if (reply == null) {
          reply = cfg.optString("fallback");
          wait = 12 * 3600000L;
        }
        if (reply.isEmpty()) return;
        long now = System.currentTimeMillis();
        Long any = times.get(chat), same = times.get(chat + reply);
        if ((any != null && now - any < 15000) || (same != null && now - same < wait)) return;

        for (Notification.Action a : n.actions) {
          RemoteInput[] inputs = a.getRemoteInputs();
          if (inputs == null) continue;
          Bundle results = new Bundle();
          for (RemoteInput in : inputs) results.putCharSequence(in.getResultKey(), reply);
          Intent i = new Intent();
          RemoteInput.addResultsToIntent(inputs, i, results);
          a.actionIntent.send(this, 0, i);
          times.put(chat, now);
          times.put(chat + reply, now);
          sent.put(chat, reply);
          return;
        }
      } catch (Exception e) {
        android.util.Log.w("StraptomBot", e);
      }
    }
  }
}
