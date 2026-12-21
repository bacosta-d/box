package com.bacosta.d.box.sim;

/* Derived from Ritel-T/SamsungRegionOverride (MIT); adapted for Nrfr Android 17. */

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.os.SystemClock;
import android.telephony.CarrierConfigManager;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.Log;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Short-lived instrumentation started by box's root bridge.
 *
 * <p>CarrierConfig overrides are rejected when written directly by the shell UID on recent
 * Samsung firmware. Instrumentation lets the app process temporarily adopt the shell phone-state
 * permissions while preserving the app's package identity expected by the service.</p>
 */
public final class CarrierConfigInstrumentation extends Instrumentation {
    private static final String TAG = "BoxSimCountry";
    private static final String KEY_COUNTRY_ISO = "sim_country_iso_override_string";
    private static final String ARG_ACTION = "action";
    private static final String ARG_SUB_ID = "sub_id";
    private static final String ARG_COUNTRY_ISO = "country_iso";
    private static final String ARG_OPERATOR_NUMERIC = "expected_operator_numeric";
    private static final String ARG_TOKEN = "sro_permission_token";
    private static final String STATUS_KEY = "sro_permission_request";
    private static final String ACTION_APPLY = "apply";
    private static final String ACTION_RESTORE = "restore";
    static final String RESULT_MESSAGE_BASE64 = "sro_message_b64";
    static final String RESULT_ERROR_BASE64 = "sro_error_b64";
    private static final long PERMISSION_TIMEOUT_MILLIS = 5_000L;
    private static final long SETTLE_CEILING_MILLIS = 6_000L;

    private Bundle arguments;

    @Override
    public void onCreate(Bundle arguments) {
        this.arguments = arguments == null ? Bundle.EMPTY : new Bundle(arguments);
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        int resultCode = Activity.RESULT_CANCELED;
        String stage = "delegate permissions";
        try {
            requestShellPermissions();

            String action = arguments.getString(ARG_ACTION, "");
            stage = action;
            int subId = arguments.getInt(ARG_SUB_ID, -1);
            if (subId < 0) {
                throw new IllegalArgumentException("Invalid subId: " + subId);
            }
            CarrierConfigManager manager = getTargetContext()
                    .getSystemService(CarrierConfigManager.class);
            if (manager == null) {
                throw new IllegalStateException("CarrierConfigManager is unavailable");
            }
            TelephonyManager phone = getTargetContext()
                    .getSystemService(TelephonyManager.class);
            String expectedNumeric = arguments.getString(ARG_OPERATOR_NUMERIC, "");
            String actualNumeric = phone == null ? "" : phone
                    .createForSubscriptionId(subId).getSimOperator();
            if (CountryPresets.INSTANCE.normalizeNumeric(expectedNumeric) == null
                    || !expectedNumeric.equals(actualNumeric)) {
                throw new IllegalStateException("SIM operator numeric changed before write");
            }

            String iso = requireIso(arguments.getString(ARG_COUNTRY_ISO, ""));
            PersistableBundle values = new PersistableBundle();
            values.putString(KEY_COUNTRY_ISO, iso);

            if (!ACTION_APPLY.equals(action) && !ACTION_RESTORE.equals(action)) {
                throw new IllegalArgumentException("Unknown action: " + action);
            }
            boolean settled = writeAndAwaitReload(manager, subId, values);
            if (ACTION_RESTORE.equals(action) && !settled) {
                throw new IllegalStateException("还原的 CarrierConfig 重载未获确认");
            }
            String message = ACTION_APPLY.equals(action)
                    ? "已写入临时 SIM 国家码 " + iso.toUpperCase(Locale.ROOT)
                            + "\nsubId=" + subId
                            + (settled ? "" : "\n未在超时内收到 CarrierConfig 重载广播，但写入已提交")
                    : "已还原 SIM 国家码为 " + iso.toUpperCase(Locale.ROOT);
            result.putString("message", message);
            resultCode = Activity.RESULT_OK;
        } catch (Throwable throwable) {
            if (throwable instanceof InterruptedException) Thread.currentThread().interrupt();
            result.putString("error", describeFailure(stage, throwable));
            Log.e(TAG, "CarrierConfig failed at " + stage, throwable);
        } finally {
            encodeResultValue(result, "message", RESULT_MESSAGE_BASE64);
            encodeResultValue(result, "error", RESULT_ERROR_BASE64);
            Log.i(TAG, "Finishing CarrierConfig instrumentation with code=" + resultCode);
            finish(resultCode, result);
        }
    }

    private void requestShellPermissions() throws InterruptedException {
        String token = arguments.getString(ARG_TOKEN, "");
        if (!token.matches("[a-zA-Z0-9-]{32,64}")) {
            throw new IllegalArgumentException("Missing or invalid shell permission handshake token");
        }
        Bundle request = new Bundle();
        request.putString(STATUS_KEY, token + ":" + android.os.Process.myUid());
        sendStatus(0, request);

        Context context = getTargetContext();
        long started = SystemClock.uptimeMillis();
        while (context.checkSelfPermission(Manifest.permission.MODIFY_PHONE_STATE)
                != PackageManager.PERMISSION_GRANTED
                || context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE)
                != PackageManager.PERMISSION_GRANTED) {
            long remaining = PERMISSION_TIMEOUT_MILLIS
                    - (SystemClock.uptimeMillis() - started);
            if (remaining <= 0) {
                throw new IllegalStateException("Shell permission delegation was not confirmed within "
                        + PERMISSION_TIMEOUT_MILLIS + " ms; no CarrierConfig write was attempted");
            }
            Thread.sleep(Math.min(50L, remaining));
        }
    }

    private static String describeFailure(String stage, Throwable failure) {
        return stage + ": " + failure.getClass().getName()
                + (failure.getMessage() == null ? "" : ": " + failure.getMessage());
    }

    private static void encodeResultValue(Bundle result, String sourceKey, String encodedKey) {
        String value = result.getString(sourceKey);
        if (value != null) {
            result.putString(encodedKey, Base64.getEncoder().encodeToString(
                    value.getBytes(StandardCharsets.UTF_8)));
        }
    }

    private static String requireIso(String iso) {
        String normalized = CountryPresets.INSTANCE.normalizeIso(iso);
        if (normalized == null) {
            throw new IllegalArgumentException("Country ISO must be two letters");
        }
        return normalized;
    }

    /**
     * {@code overrideConfig} returns once the bundle is accepted, while the reload runs
     * asynchronously. Wait for the framework's reload broadcast so the caller does not read the
     * old value immediately after a successful write.
     */
    private boolean writeAndAwaitReload(CarrierConfigManager manager, int subId,
            PersistableBundle values) throws Exception {
        CountDownLatch reloaded = new CountDownLatch(1);
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int changed = intent.getIntExtra(
                        CarrierConfigManager.EXTRA_SUBSCRIPTION_INDEX,
                        SubscriptionManager.INVALID_SUBSCRIPTION_ID);
                if (changed == subId) {
                    reloaded.countDown();
                }
            }
        };
        Context context = getTargetContext();
        boolean observed = false;
        IntentFilter filter = new IntentFilter(CarrierConfigManager.ACTION_CARRIER_CONFIG_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }
        try {
            invokeTransientOverride(manager, subId, values);
            observed = reloaded.await(SETTLE_CEILING_MILLIS, TimeUnit.MILLISECONDS);
        } finally {
            try {
                context.unregisterReceiver(receiver);
            } catch (Throwable ignored) {
            }
        }
        return observed;
    }

    private static void invokeTransientOverride(CarrierConfigManager manager, int subId,
            PersistableBundle values) throws Exception {
        Method method = findOverrideMethod();
        try {
            if (method.getParameterCount() == 3) {
                // The third argument is false: this app only writes transient overrides.
                method.invoke(manager, subId, values, false);
            } else {
                method.invoke(manager, subId, values);
            }
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            throw new RuntimeException(cause);
        }
    }

    @SuppressLint("BlockedPrivateApi")
    private static Method findOverrideMethod() throws NoSuchMethodException {
        try {
            return CarrierConfigManager.class.getDeclaredMethod(
                    "overrideConfig", int.class, PersistableBundle.class, boolean.class);
        } catch (NoSuchMethodException ignored) {
            return CarrierConfigManager.class.getDeclaredMethod(
                    "overrideConfig", int.class, PersistableBundle.class);
        }
    }
}
