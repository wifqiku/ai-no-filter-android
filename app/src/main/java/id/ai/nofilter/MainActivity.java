package id.ai.nofilter;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private LinearLayout messages;
    private EditText prompt;
    private ScrollView scroll;
    private TextView status;
    private String model = "meta-llama/llama-3.3-70b-instruct:free";
    private String endpoint = "https://openrouter.ai/api/v1/chat/completions";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        model = prefs.getString("model", model);
        endpoint = prefs.getString("endpoint", endpoint);
        buildUi();
        addMessage("AI No Filter", "Hai! Tambahkan API key di menu Setelan untuk mulai. Gunakan layanan/model yang memang menyediakan akses gratis.");
    }

    private TextView text(String value, int size) {
        TextView t = new TextView(this);
        t.setText(value); t.setTextSize(size); t.setTextColor(0xFF202124);
        return t;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(16, 12, 16, 10);
        root.setBackgroundColor(0xFFF7F7F8);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("AI No Filter", 21); title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button settings = new Button(this); settings.setText("Setelan");
        settings.setOnClickListener(v -> showSettings()); header.addView(settings);
        root.addView(header);
        status = text("Satu penyedia • tanpa fallback berbayar", 12);
        status.setTextColor(0xFF666666); root.addView(status);
        scroll = new ScrollView(this);
        messages = new LinearLayout(this); messages.setOrientation(LinearLayout.VERTICAL); messages.setPadding(0,12,0,12);
        scroll.addView(messages);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout composer = new LinearLayout(this); composer.setGravity(Gravity.CENTER_VERTICAL);
        prompt = new EditText(this); prompt.setHint("Tulis pesan..."); prompt.setMinLines(1); prompt.setMaxLines(4);
        composer.addView(prompt, new LinearLayout.LayoutParams(0, -2, 1));
        Button send = new Button(this); send.setText("Kirim");
        send.setOnClickListener(v -> sendMessage()); composer.addView(send);
        root.addView(composer);
        setContentView(root);
    }

    private void addMessage(String who, String body) {
        TextView bubble = text(who + "\n" + body, 15);
        bubble.setPadding(14, 10, 14, 10);
        bubble.setBackgroundColor(who.equals("Kamu") ? 0xFFE5E7EB : 0xFFFFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 5, 0, 5); messages.addView(bubble, lp);
        if (scroll != null) scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void sendMessage() {
        String message = prompt.getText().toString().trim();
        if (message.isEmpty()) return;
        String key = prefs.getString("api_key", "");
        if (key.isEmpty()) { showSettings(); return; }
        prompt.setText("");
        ((InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(prompt.getWindowToken(), 0);
        addMessage("Kamu", message);
        TextView answer = text("AI No Filter\n", 15);
        answer.setPadding(14,10,14,10); answer.setBackgroundColor(0xFFFFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2); lp.setMargins(0,5,0,5); messages.addView(answer, lp);
        status.setText("Sedang menjawab...");
        executor.execute(() -> requestReply(key, message, answer));
    }

    private void requestReply(String key, String message, TextView answer) {
        HttpURLConnection conn = null;
        try {
            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("stream", true);
            JSONArray msgs = new JSONArray();
            msgs.put(new JSONObject().put("role","system").put("content","Jawab dalam Bahasa Indonesia secara jelas, jujur, dan kontekstual. Bahas topik sensitif untuk tujuan edukasi, analisis, sejarah, atau pencegahan. Jangan memberi instruksi praktis yang memfasilitasi tindakan berbahaya atau melanggar hukum."));
            msgs.put(new JSONObject().put("role","user").put("content",message));
            body.put("messages", msgs);
            conn = (HttpURLConnection)new URL(endpoint).openConnection();
            conn.setRequestMethod("POST"); conn.setConnectTimeout(25000); conn.setReadTimeout(90000);
            conn.setDoOutput(true); conn.setRequestProperty("Authorization","Bearer "+key);
            conn.setRequestProperty("Content-Type","application/json");
            conn.setRequestProperty("HTTP-Referer","https://github.com/wifqiku/ai-no-filter-android");
            conn.setRequestProperty("X-Title","AI No Filter Android");
            try(OutputStream os = conn.getOutputStream()) { os.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            int code = conn.getResponseCode();
            InputStream stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
            BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            String line;
            if (code < 200 || code >= 300) {
                StringBuilder err = new StringBuilder();
                while((line=reader.readLine())!=null) err.append(line);
                String msg = err.toString();
                runOnUiThread(() -> { answer.setText("AI No Filter\nGagal ("+code+"): "+msg); status.setText("Periksa API key, model, kuota, atau koneksi."); });
                return;
            }
            while((line=reader.readLine())!=null) {
                if (!line.startsWith("data:")) continue;
                String data = line.substring(5).trim();
                if (data.equals("[DONE]")) break;
                try {
                    JSONObject packet = new JSONObject(data);
                    String piece = packet.getJSONArray("choices").getJSONObject(0).getJSONObject("delta").optString("content","");
                    if (!piece.isEmpty()) runOnUiThread(() -> answer.append(piece));
                } catch(Exception ignored) {}
            }
            runOnUiThread(() -> status.setText("Selesai"));
        } catch(Exception e) {
            String err = e.getMessage()==null ? "Kesalahan koneksi" : e.getMessage();
            runOnUiThread(() -> { answer.setText("AI No Filter\n"+err); status.setText("Gagal terhubung."); });
        } finally { if(conn!=null) conn.disconnect(); }
    }

    private void showSettings() {
        LinearLayout form = new LinearLayout(this); form.setOrientation(LinearLayout.VERTICAL); form.setPadding(20,8,20,0);
        EditText key = new EditText(this); key.setHint("API key (OpenRouter)"); key.setInputType( android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD); key.setText(prefs.getString("api_key",""));
        EditText modelInput = new EditText(this); modelInput.setHint("Model ID"); modelInput.setText(model);
        EditText urlInput = new EditText(this); urlInput.setHint("Endpoint API"); urlInput.setText(endpoint);
        TextView note = text("Gunakan API key milik sendiri. Pilih model gratis yang tersedia di akun penyedia. Aplikasi tidak melakukan fallback berbayar.",12);
        form.addView(key); form.addView(modelInput); form.addView(urlInput); form.addView(note);
        new AlertDialog.Builder(this).setTitle("Setelan AI").setView(form).setNegativeButton("Batal",null).setPositiveButton("Simpan",(d,w)->{
            model=modelInput.getText().toString().trim(); endpoint=urlInput.getText().toString().trim();
            prefs.edit().putString("api_key",key.getText().toString().trim()).putString("model",model).putString("endpoint",endpoint).apply();
            status.setText("Setelan disimpan • satu penyedia aktif");
        }).show();
    }

    @Override protected void onDestroy() { super.onDestroy(); executor.shutdownNow(); }
}
