package vn.longtrinh.gymtrack;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Spinner;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.List;

public class ConfigActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setResult(RESULT_CANCELED);
        int widget = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        if (widget == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish();
            return;
        }
        Store s = new Store(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 48, 48, 48);
        TextView title = new TextView(this);
        title.setTextSize(20);
        List<JSONObject> habits = s.habits();
        title.setText(habits.isEmpty()
                ? s.t("Create or import a track in the app first.", "Hãy tạo hoặc import track trong app trước.")
                : s.t("Choose a track", "Chọn track"));
        box.addView(title);
        RadioGroup group = new RadioGroup(this);
        String current = s.prefs.getString("widget_" + widget, "");
        for (int i = 0; i < habits.size(); i++) {
            RadioButton r = new RadioButton(this);
            r.setId(i + 1);
            r.setText(habits.get(i).optString("name"));
            group.addView(r);
            if (i == 0 || habits.get(i).optString("id").equals(current)) group.check(i + 1);
        }
        box.addView(group);
        TextView label = new TextView(this);
        SeekBar alpha = new SeekBar(this);
        alpha.setMax(100);
        alpha.setProgress(s.prefs.getInt("alpha_" + widget, s.prefs.getInt("alpha_default", 55)));
        String text = s.t("Background opacity: ", "Độ đậm của nền: ");
        label.setText(text + alpha.getProgress() + "%");
        alpha.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int value, boolean user) { label.setText(text + value + "%"); }
            public void onStartTrackingTouch(SeekBar bar) { }
            public void onStopTrackingTouch(SeekBar bar) { }
        });
        box.addView(label);
        box.addView(alpha);
        TextView colorLabel = new TextView(this);
        colorLabel.setText(s.t("Background colour", "Màu nền"));
        box.addView(colorLabel);
        Spinner background = new Spinner(this);
        background.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, s.backgroundNames()));
        background.setSelection(s.prefs.getInt("bg_" + widget, s.prefs.getInt("bg_default", 0)));
        box.addView(background);
        Button ok = new Button(this);
        ok.setText("OK");
        ok.setEnabled(!habits.isEmpty());
        ok.setOnClickListener(view -> {
            s.prefs.edit()
                    .putString("widget_" + widget, habits.get(group.getCheckedRadioButtonId() - 1).optString("id"))
                    .putInt("alpha_" + widget, alpha.getProgress())
                    .putInt("bg_" + widget, background.getSelectedItemPosition())
                    .apply();
            GymWidget.update(this, AppWidgetManager.getInstance(this), widget);
            setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget));
            finish();
        });
        box.addView(ok);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        setContentView(scroll);
    }
}
