package ma.veille.marches;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    EditText keywords, exclude;
    TextView status, recent;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);

        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        root.addView(label("Établissements / mots-clés à surveiller (un par ligne)\nex : Commune de Casablanca, ONEE, informatique"));
        keywords = field(4);
        root.addView(keywords);
        root.addView(label("Mots à exclure (optionnel)"));
        exclude = field(2);
        root.addView(exclude);

        root.addView(button("💾  Enregistrer et activer la veille", v -> save()));
        root.addView(button("🔄  Vérifier maintenant", v -> checkNow()));
        root.addView(button("🔋  Autoriser en arrière-plan (batterie)", v -> battery()));
        root.addView(button("🌐  Ouvrir le portail", v ->
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Checker.BASE)))));

        status = label("");
        root.addView(status);
        root.addView(label("Dernières correspondances :"));
        recent = label("");
        recent.setTextIsSelectable(true);
        root.addView(recent);

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);

        SharedPreferences p = Checker.prefs(this);
        keywords.setText(p.getString("keywords", ""));
        exclude.setText(p.getString("exclude", ""));
        refresh();
        if (p.getBoolean("active", false)) CheckJob.schedule(this);
    }

    TextView label(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextSize(15);
        tv.setPadding(0, 24, 0, 8);
        return tv;
    }

    EditText field(int lines) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setMinLines(lines);
        e.setGravity(Gravity.TOP);
        return e;
    }

    Button button(String t, android.view.View.OnClickListener l) {
        Button btn = new Button(this);
        btn.setText(t);
        btn.setAllCaps(false);
        btn.setOnClickListener(l);
        return btn;
    }

    void save() {
        Checker.prefs(this).edit().putString("keywords", keywords.getText().toString())
                .putString("exclude", exclude.getText().toString()).putBoolean("active", true).apply();
        CheckJob.schedule(this);
        Toast.makeText(this, "Veille activée : vérification toutes les 30 min", Toast.LENGTH_LONG).show();
        checkNow();
    }

    void checkNow() {
        status.setText("Vérification en cours…");
        new Thread(() -> {
            Checker.run(getApplicationContext(), true);
            runOnUiThread(this::refresh);
        }).start();
    }

    void battery() {
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    void refresh() {
        SharedPreferences p = Checker.prefs(this);
        status.setText("Dernière vérification : " + p.getString("status", "jamais"));
        recent.setText(p.getString("recent", "(aucune pour l'instant)"));
    }
}
