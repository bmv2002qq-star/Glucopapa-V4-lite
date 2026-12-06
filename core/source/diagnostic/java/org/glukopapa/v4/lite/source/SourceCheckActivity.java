package org.glukopapa.v4.lite.source;

import android.app.Activity;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.glukopapa.v4.lite.cgm.CgmIntake;

public final class SourceCheckActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(
        1, 1, 0, TimeUnit.MILLISECONDS, new SynchronousQueue<>());
    private EditText signer, version;
    private Button check;
    private TextView result;
    private CancellationSignal active;
    private Runnable timeout;
    private boolean visible;
    private static final String WAITING = "Проверка ещё не выполнена";
    private static final String TIMEOUT = "xDrip не ответил вовремя. Данные не использованы.";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        var body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        body.setPadding(pad, pad, pad, pad);
        body.setFocusableInTouchMode(true);
        var scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            var bars = insets.getInsets(android.view.WindowInsets.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        scroll.addView(body);
        setContentView(scroll);
        var title = label(body, "Проверка подключения xDrip");
        title.setTextSize(22);
        title.setAccessibilityHeading(true);
        label(body, "Только диагностика. Не показывает значения глюкозы, не записывает историю и не даёт рекомендаций.");
        label(body, "Укажите подпись и номер версии из проверенного APK xDrip. Этому телефону не предлагается автоматически доверять установленному приложению.");
        signer = field(body, "SHA-256 сертификата xDrip", 128,
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        version = field(body, "Числовой versionCode xDrip", 19, InputType.TYPE_CLASS_NUMBER);
        check = new Button(this);
        check.setText("Проверить источник");
        check.setOnClickListener(v -> begin());
        body.addView(check);
        result = label(body, WAITING);
        result.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.requestFocus();
    }

    private TextView label(LinearLayout body, String text) {
        var view = new TextView(this);
        view.setText(text);
        body.addView(view);
        return view;
    }

    private EditText field(LinearLayout body, String title, int max, int type) {
        var view = new EditText(this);
        view.setHint(title);
        view.setContentDescription(title);
        view.setSingleLine();
        view.setInputType(type);
        view.setFilters(new InputFilter[] {new InputFilter.LengthFilter(max)});
        view.setSaveEnabled(false);
        view.setImportantForAutofill(EditText.IMPORTANT_FOR_AUTOFILL_NO);
        body.addView(view);
        return view;
    }

    @Override protected void onStart() { super.onStart(); visible = true; }

    @Override protected void onStop() {
        visible = false;
        if (active != null) {
            abandon(active);
            result.setText(WAITING);
        }
        super.onStop();
    }

    @Override protected void onDestroy() { worker.shutdownNow(); super.onDestroy(); }

    private void begin() {
        if (!visible || active != null) return;
        final XdripDisplayContract.Pin pin;
        try {
            String sha = signer.getText().toString().trim();
            if (sha.matches("(?i)[0-9a-f]{2}(:[0-9a-f]{2}){31}")) sha = sha.replace(":", "");
            pin = new XdripDisplayContract.Pin(XdripDisplayContract.DEFAULT_PACKAGE, XdripDisplayContract.AUTHORITY,
                sha.toLowerCase(Locale.ROOT), Long.parseLong(version.getText().toString().trim()));
        } catch (IllegalArgumentException e) {
            result.setText("Введите SHA-256 сертификата и положительный versionCode.");
            return;
        }

        var request = new CancellationSignal();
        active = request;
        check.setEnabled(false);
        result.setText("Проверяю соединение…");
        timeout = () -> {
            if (active == request) {
                abandon(request);
                result.setText(TIMEOUT);
            }
        };
        main.postDelayed(timeout, 5000);
        try {
            worker.execute(() -> {
                String next;
                try {
                    var status = AndroidDisplayStatus.check(getApplicationContext(), request, "local-diagnostics", pin,
                        Clock.systemUTC(), Duration.ofMinutes(10), new CgmIntake(Duration.ZERO));
                    next = message(status.state());
                } catch (RuntimeException e) {
                    next = "Источник недоступен. Данные не использованы.";
                }
                String value = next;
                main.post(() -> {
                    if (!visible || active != request || isFinishing()) return;
                    finishRequest(request);
                    result.setText(value);
                });
            });
        } catch (RejectedExecutionException e) {
            finishRequest(request);
            result.setText("Предыдущий запрос ещё завершается. Повторите позже.");
        }
    }

    private void finishRequest(CancellationSignal request) {
        if (active != request) return;
        active = null;
        main.removeCallbacks(timeout);
        timeout = null;
        check.setEnabled(true);
    }

    private void abandon(CancellationSignal request) {
        finishRequest(request);
        // Cancellation can call into the platform; do not block UI or retain the Activity.
        var cancel = new Thread(request::cancel, "source-check-cancel");
        cancel.setDaemon(true);
        cancel.start();
    }

    static String message(DisplaySourceStatus.State state) {
        return switch (state) {
            case NOT_CONFIGURED -> "Источник не настроен.";
            case ABSENT -> "Провайдер xDrip не найден.";
            case IDENTITY_REJECTED -> "Подпись или версия источника не совпадает. Чтение запрещено.";
            case IDENTITY_CHANGED -> "Источник изменился во время проверки. Ответ отброшен.";
            case READ_DENIED -> "xDrip не разрешил чтение данных.";
            case UNAVAILABLE -> "Источник недоступен. Данные не использованы.";
            case NO_SAMPLE -> "xDrip не вернул показание.";
            case INVALID_SAMPLE -> "xDrip вернул некорректную запись. Она отклонена.";
            case FRESHNESS_UNKNOWN -> "Свежесть показания подтвердить не удалось.";
            case STALE_DISPLAY_ONLY -> "xDrip ответил. Показание помечено как устаревшее.";
            case RECENT_DISPLAY_ONLY -> "xDrip ответил и вернул недавнее показание. История не проверена.";
        };
    }
}
