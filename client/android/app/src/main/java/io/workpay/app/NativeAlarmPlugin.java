package io.workpay.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import org.json.JSONObject;
import java.util.Map;

@CapacitorPlugin(name = "NativeAlarm")
public class NativeAlarmPlugin extends Plugin {
    private static final String PREFS_NAME = "workpay_native_alarms";
    private static NativeAlarmPlugin instance = null;
    private static JSObject pendingAlarm = null;

    @Override
    public void load() {
        super.load();
        instance = this;
    }

    public static void setPendingAlarm(Intent intent) {
        if (intent == null || !intent.getBooleanExtra("WORKPAY_ALARM_AUTO_OPEN", false)) {
            return;
        }

        JSObject obj = new JSObject();
        obj.put("alarmId", intent.getStringExtra("alarmId"));
        obj.put("title", intent.getStringExtra("title"));
        obj.put("body", intent.getStringExtra("body"));
        obj.put("type", intent.getStringExtra("type"));
        obj.put("employeeId", intent.getStringExtra("employeeId"));
        obj.put("employeeName", intent.getStringExtra("employeeName"));
        obj.put("overtimeHours", intent.getDoubleExtra("overtimeHours", 0.0));
        pendingAlarm = obj;

        if (instance != null) {
            instance.notifyListeners("alarmTriggered", obj, true);
        }
    }

    public static void notifyAlarmDismissed() {
        if (instance != null) {
            instance.notifyListeners("alarmDismissed", new JSObject(), true);
        }
    }

    @PluginMethod
    public void getPendingAlarm(PluginCall call) {
        if (pendingAlarm != null) {
            JSObject res = new JSObject();
            res.put("alarm", pendingAlarm);
            pendingAlarm = null;
            call.resolve(res);
        } else {
            call.resolve(new JSObject());
        }
    }

    @PluginMethod
    public void stopAlarm(PluginCall call) {
        AlarmSoundPlayer.stop();
        call.resolve();
    }

    @PluginMethod
    public void checkOverlayPermission(PluginCall call) {
        boolean canDraw = true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            canDraw = Settings.canDrawOverlays(getContext());
        }
        JSObject res = new JSObject();
        res.put("canDrawOverlays", canDraw);
        call.resolve(res);
    }

    @PluginMethod
    public void requestOverlayPermission(PluginCall call) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                Intent intent = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getContext().getPackageName())
                );
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(intent);
            } catch (Exception e) {
                Intent fallback = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION);
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(fallback);
            }
        }
        call.resolve();
    }

    /** Reports the two things that most often make alarms skip days on real phones. */
    @PluginMethod
    public void checkAlarmReliability(PluginCall call) {
        Context ctx = getContext();
        boolean canExact = true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            canExact = am != null && am.canScheduleExactAlarms();
        }
        boolean ignoringBattery = true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            ignoringBattery = pm != null && pm.isIgnoringBatteryOptimizations(ctx.getPackageName());
        }
        JSObject res = new JSObject();
        res.put("canScheduleExactAlarms", canExact);
        res.put("ignoringBatteryOptimizations", ignoringBattery);
        res.put("manufacturer", Build.MANUFACTURER);
        call.resolve(res);
    }

    @PluginMethod
    public void requestExactAlarmPermission(PluginCall call) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                Intent intent = new Intent(
                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:" + getContext().getPackageName())
                );
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(intent);
            } catch (Exception ignored) {}
        }
        call.resolve();
    }

    @PluginMethod
    public void requestIgnoreBatteryOptimizations(PluginCall call) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                Intent intent = new Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getContext().getPackageName())
                );
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(intent);
            } catch (Exception e) {
                try {
                    Intent fallback = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
                    fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    getContext().startActivity(fallback);
                } catch (Exception ignored) {}
            }
        }
        call.resolve();
    }

    @PluginMethod
    public void scheduleAlarm(PluginCall call) {
        String id = call.getString("id");
        Double triggerTimeMsVal = call.getData().optDouble("triggerTimeMs");
        if (id == null || Double.isNaN(triggerTimeMsVal) || triggerTimeMsVal <= 0) {
            call.reject("Missing required parameters: id or triggerTimeMs");
            return;
        }

        long triggerTimeMs = triggerTimeMsVal.longValue();
        String title = call.getString("title", "WorkPay Alarm");
        String body = call.getString("body", "Alarm triggered");
        String type = call.getString("type", "overtime");
        String employeeId = call.getString("employeeId");
        String employeeName = call.getString("employeeName");
        double otHours = call.getData().optDouble("overtimeHours", 0.0);
        boolean repeatsDaily = call.getBoolean("repeatsDaily", false);

        scheduleAlarmExact(
            getContext(),
            id,
            triggerTimeMs,
            title,
            body,
            type,
            employeeId,
            employeeName,
            otHours,
            repeatsDaily
        );

        call.resolve();
    }

    @PluginMethod
    public void cancelAlarm(PluginCall call) {
        String id = call.getString("id");
        if (id == null) {
            call.reject("Missing id parameter");
            return;
        }

        cancelAlarmExact(getContext(), id);
        AlarmSoundPlayer.stop();
        call.resolve();
    }

    public static void scheduleAlarmExact(
        Context context,
        String id,
        long triggerTimeMs,
        String title,
        String body,
        String type,
        String employeeId,
        String employeeName,
        double overtimeHours,
        boolean repeatsDaily
    ) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;

            Intent intent = new Intent(context, AlarmReceiver.class);
            intent.setAction(AlarmReceiver.ACTION_ALARM_TRIGGER);
            intent.putExtra("alarmId", id);
            intent.putExtra("title", title);
            intent.putExtra("body", body);
            intent.putExtra("type", type);
            intent.putExtra("employeeId", employeeId);
            intent.putExtra("employeeName", employeeName);
            intent.putExtra("overtimeHours", overtimeHours);
            intent.putExtra("repeatsDaily", repeatsDaily);
            intent.putExtra("triggerTimeMs", triggerTimeMs);

            int requestCode = Math.abs(id.hashCode() % 100000) + 1000;
            PendingIntent operationIntent = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );

            Intent showIntent = new Intent(context, MainActivity.class);
            showIntent.setAction(Intent.ACTION_MAIN);
            showIntent.addCategory(Intent.CATEGORY_LAUNCHER);
            PendingIntent showPendingIntent = PendingIntent.getActivity(
                context,
                requestCode,
                showIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );

            // Attempt exact alarm clock schedule with fallbacks to avoid SecurityException
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    if (am.canScheduleExactAlarms()) {
                        AlarmManager.AlarmClockInfo clockInfo = new AlarmManager.AlarmClockInfo(triggerTimeMs, showPendingIntent);
                        am.setAlarmClock(clockInfo, operationIntent);
                    } else {
                        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTimeMs, operationIntent);
                    }
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    AlarmManager.AlarmClockInfo clockInfo = new AlarmManager.AlarmClockInfo(triggerTimeMs, showPendingIntent);
                    am.setAlarmClock(clockInfo, operationIntent);
                } else {
                    am.setExact(AlarmManager.RTC_WAKEUP, triggerTimeMs, operationIntent);
                }
            } catch (SecurityException se) {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTimeMs, operationIntent);
                    } else {
                        am.set(AlarmManager.RTC_WAKEUP, triggerTimeMs, operationIntent);
                    }
                } catch (Exception ignored) {}
            }

            // Save alarm specification to SharedPreferences for device reboot recovery
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            JSONObject json = new JSONObject();
            json.put("id", id);
            json.put("triggerTimeMs", triggerTimeMs);
            json.put("title", title);
            json.put("body", body);
            json.put("type", type);
            json.put("employeeId", employeeId);
            json.put("employeeName", employeeName);
            json.put("overtimeHours", overtimeHours);
            json.put("repeatsDaily", repeatsDaily);
            prefs.edit().putString(id, json.toString()).apply();

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static void cancelAlarmExact(Context context, String id) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am != null) {
                Intent intent = new Intent(context, AlarmReceiver.class);
                intent.setAction(AlarmReceiver.ACTION_ALARM_TRIGGER);
                int requestCode = Math.abs(id.hashCode() % 100000) + 1000;
                PendingIntent operationIntent = PendingIntent.getBroadcast(
                    context,
                    requestCode,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                );
                am.cancel(operationIntent);
            }

            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            prefs.edit().remove(id).apply();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static void rescheduleAllOnBoot(Context context) {
        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            Map<String, ?> all = prefs.getAll();
            long now = System.currentTimeMillis();

            for (Map.Entry<String, ?> entry : all.entrySet()) {
                Object val = entry.getValue();
                if (val instanceof String) {
                    JSONObject json = new JSONObject((String) val);
                    String id = json.optString("id");
                    long triggerTimeMs = json.optLong("triggerTimeMs");
                    String title = json.optString("title");
                    String body = json.optString("body");
                    String type = json.optString("type");
                    String employeeId = json.optString("employeeId");
                    String employeeName = json.optString("employeeName");
                    double overtimeHours = json.optDouble("overtimeHours", 0.0);
                    boolean repeatsDaily = json.optBoolean("repeatsDaily", false);

                    if (repeatsDaily) {
                        while (triggerTimeMs <= now) {
                            triggerTimeMs += 24L * 60L * 60L * 1000L;
                        }
                        scheduleAlarmExact(context, id, triggerTimeMs, title, body, type, employeeId, employeeName, overtimeHours, true);
                    } else if (triggerTimeMs > now) {
                        scheduleAlarmExact(context, id, triggerTimeMs, title, body, type, employeeId, employeeName, overtimeHours, false);
                    } else {
                        prefs.edit().remove(id).apply();
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
