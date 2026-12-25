package id.ai.nofilter;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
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
import java.security.KeyStore;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import android.util.Base64;

public class MainActivity extends Activity {
    private static final String KEY_ALIAS = "ai_no_filter_api_key_v1";
    private static final int MAX_HISTORY = 40;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private LinearLayout messages;
    private EditText prompt;
    private ScrollView scroll;
    private TextView status;
    private Button sendButton;
    private JSONArray history = new JSONArray();
    private String model = "meta-llama/llama-3.3-70b-instruct:free";
    private String endpoint = "https://openrouter.ai/api/v1/chat/completions";
    private volatile HttpURLConnection activeConnection;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        model = prefs.getString("model", model);
        endpoint = prefs.getString("endpoint", endpoint);
        loadHistory();
        buildUi();
        if (history.length() == 0) {
            addMessage("AI No Filter", "Halo! Saya siap membantu. Masukkan API key penyedia AI gratis di Setelan untuk mulai. Tidak ada layanan berbayar yang akan diaktifkan otomatis.");
        } else {
            renderHistory();
        }
    }

    private TextView text(String value, int size) {
        TextView t = new TextView(this);
        t.setText(value); t.setTextSize(size); t.setTextColor(0xFF202124);
        return t;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(14, 8, 14, 8);
        root.setBackgroundColor(0xFFF7F7F8);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("AI No Filter", 21); title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button fresh = new Button(this); fresh.setText("Chat baru");
        fresh.setOnClickListener(v -> new AlertDialog.Builder(this).setMessage("Hapus percakapan di perangkat ini?").setNegativeButton("Batal",null).setPositiveButton("Hapus",(d,w)->clearHistory()).show());
        header.addView(fresh);
        Button settings = new Button(this); settings.setText("Setelan");
        settings.setOnClickListener(v -> showSettings()); header.addView(settings);
        root.addView(header);
        status = text("Satu AI utama • streaming • tanpa fallback berbayar", 12);
        status.setTextColor(0xFF666666); root.addView(status);
        scroll = new ScrollView(this);
        messages = new LinearLayout(this); messages.setOrientation(LinearLayout.VERTICAL); messages.setPadding(0,10,0,10);
        scroll.addView(messages);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout composer = new LinearLayout(this); composer.setGravity(Gravity.CENTER_VERTICAL);
        prompt = new EditText(this); prompt.setHint("Tulis pesan..."); prompt.setMinLines(1); prompt.setMaxLines(4);
        composer.addView(prompt, new LinearLayout.LayoutParams(0, -2, 1));
        sendButton = new Button(this); sendButton.setText("Kirim");
        sendButton.setOnClickListener(v -> sendMessage()); composer.addView(sendButton);
        root.addView(composer);
        setContentView(root);
    }

    private void addBubble(String who, String body) {
        TextView bubble = text(who + "\n" + body, 15);
        bubble.setPadding(14, 10, 14, 10);
        bubble.setBackgroundColor(who.equals("Kamu") ? 0xFFE5E7EB : 0xFFFFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 5, 0, 5); messages.addView(bubble, lp);
        if (scroll != null) scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void addMessage(String who, String body) {
        addBubble(who, body);
        if (who.equals("Kamu")) appendHistory("user", body);
        else if (who.equals("AI No Filter")) appendHistory("assistant", body);
    }

    private void appendHistory(String role, String content) {
        try {
            history.put(new JSONObject().put("role", role).put("content", content));
            while (history.length() > MAX_HISTORY) {
                JSONArray trimmed = new JSONArray();
                for (int i = 2; i < history.length(); i++) trimmed.put(history.get(i));
                history = trimmed;
            }
            prefs.edit().putString("chat_history", history.toString()).apply();
        } catch(Exception ignored) {}
    }

    private void loadHistory() {
        try { history = new JSONArray(prefs.getString("chat_history", "[]")); }
        catch(Exception e) { history = new JSONArray(); }
    }

    private void renderHistory() {
        for (int i=0; i<history.length(); i++) {
            JSONObject item = history.optJSONObject(i);
            if (item == null) continue;
            String role = item.optString("role","");
            String who = role.equals("user") ? "Kamu" : "AI No Filter";
            addBubble(who, item.optString("content",""));
        }
    }

    private void clearHistory() {
        history = new JSONArray();
        prefs.edit().remove("chat_history").apply();
        messages.removeAllViews();
        addMessage("AI No Filter", "Percakapan baru dimulai. Silakan tulis pertanyaan.");
    }

    private void sendMessage() {
        String message = prompt.getText().toString().trim();
        if (message.isEmpty()) return;
        String key = getApiKey();
        if (key.isEmpty()) { showSettings(); return; }
        prompt.setText("");
        ((InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(prompt.getWindowToken(), 0);
        addMessage("Kamu", message);
        TextView answer = text("AI No Filter\n", 15);
        answer.setPadding(14,10,14,10); answer.setBackgroundColor(0xFFFFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2); lp.setMargins(0,5,0,5); messages.addView(answer, lp);
        sendButton.setEnabled(false);
        status.setText("Sedang menjawab...");
        JSONArray requestHistory = new JSONArray(history.toString());
        executor.execute(() -> requestReply(key, requestHistory, answer));
    }

    private void requestReply(String key, JSONArray conversation, TextView answer) {
        HttpURLConnection conn = null;
        StringBuilder fullAnswer = new StringBuilder();
        try {
            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("stream", true);
            JSONArray msgs = new JSONArray();
            msgs.put(new JSONObject().put("role","system").put("content","Jawab dalam Bahasa Indonesia secara jelas, jujur, dan kontekstual. Bahas topik sensitif untuk tujuan edukasi, analisis, sejarah, jurnalistik, atau pencegahan. Jangan memberi instruksi praktis yang memfasilitasi tindakan berbahaya atau melanggar hukum."));
            for(int i=0;i<conversation.length();i++) msgs.put(conversation.getJSONObject(i));
            body.put("messages", msgs);
            conn = (HttpURLConnection)new URL(endpoint).openConnection();
            activeConnection = conn;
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
                String friendly = explainError(code, err.toString());
                runOnUiThread(() -> { answer.setText("AI No Filter\n"+friendly); status.setText("Permintaan gagal."); sendButton.setEnabled(true); });
                return;
            }
            while((line=reader.readLine())!=null) {
                if (!line.startsWith("data:")) continue;
                String data = line.substring(5).trim();
                if (data.equals("[DONE]")) break;
                try {
                    JSONObject packet = new JSONObject(data);
                    String piece = packet.getJSONArray("choices").getJSONObject(0).getJSONObject("delta").optString("content","");
                    if (!piece.isEmpty()) {
                        fullAnswer.append(piece);
                        runOnUiThread(() -> answer.append(piece));
                    }
                } catch(Exception ignored) {}
            }
            if (fullAnswer.length() > 0) appendHistory("assistant", fullAnswer.toString());
            runOnUiThread(() -> { status.setText("Selesai"); sendButton.setEnabled(true); });
        } catch(Exception e) {
            String err = e.getMessage()==null ? "Kesalahan koneksi. Periksa internet dan endpoint." : e.getMessage();
            runOnUiThread(() -> { answer.setText("AI No Filter\n"+err); status.setText("Gagal terhubung."); sendButton.setEnabled(true); });
        } finally { activeConnection = null; if(conn!=null) conn.disconnect(); }
    }

    private String explainError(int code, String raw) {
        if (code == 401) return "API key tidak valid. Periksa kembali kunci di Setelan.";
        if (code == 402 || code == 429) return "Kuota atau batas penggunaan model sedang habis. Coba lagi nanti atau pilih model gratis lain.";
        if (code == 404) return "Model atau endpoint tidak ditemukan. Periksa Model ID dan endpoint.";
        if (code >= 500) return "Server penyedia AI sedang bermasalah. Coba beberapa saat lagi.";
        return "Permintaan ditolak (HTTP "+code+"). Periksa pengaturan model dan API key.";
    }

    private SecretKey getOrCreateSecretKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) return ((KeyStore.SecretKeyEntry)ks.getEntry(KEY_ALIAS,null)).getSecretKey();
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build());
        return generator.generateKey();
    }

    private void saveApiKey(String value) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey());
            byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            String stored = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + ":" + Base64.encodeToString(encrypted, Base64.NO_WRAP);
            prefs.edit().putString("api_key_enc", stored).remove("api_key").apply();
        } catch(Exception e) {
            new AlertDialog.Builder(this).setMessage("Gagal mengamankan API key di perangkat.").setPositiveButton("OK",null).show();
        }
    }

    private String getApiKey() {
        String stored = prefs.getString("api_key_enc", "");
        if (!stored.isEmpty()) {
            try {
                String[] parts = stored.split(":",2);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), new javax.crypto.spec.GCMParameterSpec(128, Base64.decode(parts[0],Base64.NO_WRAP)));
                return new String(cipher.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)), StandardCharsets.UTF_8);
            } catch(Exception e) { return ""; }
        }
        String legacy = prefs.getString("api_key", "");
        if (!legacy.isEmpty()) saveApiKey(legacy);
        return legacy;
    }

    private void showSettings() {
        LinearLayout form = new LinearLayout(this); form.setOrientation(LinearLayout.VERTICAL); form.setPadding(20,8,20,0);
        EditText key = new EditText(this); key.setHint("API key (OpenRouter)"); key.setSingleLine(true);
        String existing = getApiKey(); if(!existing.isEmpty()) key.setText(existing);
        key.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText modelInput = new EditText(this); modelInput.setHint("Model ID"); modelInput.setText(model);
        EditText urlInput = new EditText(this); urlInput.setHint("Endpoint API"); urlInput.setText(endpoint);
        TextView note = text("Satu AI utama melalui endpoint kompatibel OpenAI. API key dienkripsi memakai Android Keystore. Pilih model gratis di akun penyedia; aplikasi tidak akan pindah ke layanan berbayar otomatis.",12);
        form.addView(key); form.addView(modelInput); form.addView(urlInput); form.addView(note);
        new AlertDialog.Builder(this).setTitle("Setelan AI").setView(form).setNegativeButton("Batal",null).setPositiveButton("Simpan",(d,w)->{
            model=modelInput.getText().toString().trim(); endpoint=urlInput.getText().toString().trim();
            if(model.isEmpty()) model="meta-llama/llama-3.3-70b-instruct:free";
            if(endpoint.isEmpty()) endpoint="https://openrouter.ai/api/v1/chat/completions";
            saveApiKey(key.getText().toString().trim());
            prefs.edit().putString("model",model).putString("endpoint",endpoint).apply();
            status.setText("Setelan disimpan • satu AI aktif");
        }).show();
    }

    @Override protected void onDestroy() {
        if(activeConnection!=null) activeConnection.disconnect();
        super.onDestroy(); executor.shutdownNow();
    }
}
