package id.ai.nofilter;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;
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
    private String model = "z-ai/glm-5.3:free";
    private String endpoint = "https://openrouter.ai/api/v1/chat/completions";
    private volatile HttpURLConnection activeConnection;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        // Resize the chat area when the keyboard opens; keep the composer in the visible area.
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (android.os.Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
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

    private int dp(float v) { return (int)(v * getResources().getDisplayMetrics().density + 0.5f); }

    private android.graphics.drawable.GradientDrawable rounded(int color, int radius) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(color); d.setCornerRadius(dp(radius)); return d;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(8), dp(14), dp(10));
        root.setBackgroundColor(0xFFFFFFFF);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars());
                android.graphics.Insets ime = insets.getInsets(android.view.WindowInsets.Type.ime());
                int bottomInset = Math.max(bars.bottom, ime.bottom);
                view.setPadding(dp(14), bars.top + dp(8), dp(14), bottomInset + dp(10));
                return insets;
            });
            root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(2), dp(4), dp(2), dp(10));
        TextView title = text("AI No Filter", 20);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button fresh = new Button(this); fresh.setText("＋");
        fresh.setTextSize(17); fresh.setMinWidth(dp(44));
        fresh.setOnClickListener(v -> new AlertDialog.Builder(this)
            .setMessage("Mulai percakapan baru? Riwayat percakapan saat ini akan dihapus.")
            .setNegativeButton("Batal",null)
            .setPositiveButton("Chat baru",(d,w)->clearHistory()).show());
        header.addView(fresh);
        Button settings = new Button(this); settings.setText("⋮");
        settings.setTextSize(20); settings.setMinWidth(dp(44));
        settings.setOnClickListener(v -> showSettings()); header.addView(settings);
        root.addView(header);

        status = text("Model Gratis Otomatis • siap membantu", 12);
        status.setTextColor(0xFF777777);
        status.setPadding(dp(2), 0, 0, dp(6));
        root.addView(status);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        messages = new LinearLayout(this);
        messages.setOrientation(LinearLayout.VERTICAL);
        messages.setPadding(dp(2), dp(12), dp(2), dp(12));
        scroll.addView(messages);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout composer = new LinearLayout(this);
        composer.setGravity(Gravity.CENTER_VERTICAL);
        composer.setPadding(dp(12), dp(3), dp(5), dp(3));
        composer.setBackground(rounded(0xFFF2F2F2, 28));
        prompt = new EditText(this);
        prompt.setHint("Tanyakan apa saja");
        prompt.setTextSize(16);
        prompt.setMinLines(1); prompt.setMaxLines(5);
        prompt.setBackgroundColor(0x00000000);
        prompt.setPadding(dp(8), dp(9), dp(6), dp(9));
        prompt.setGravity(Gravity.CENTER_VERTICAL);
        composer.addView(prompt, new LinearLayout.LayoutParams(0, -2, 1));
        sendButton = new Button(this);
        sendButton.setText("↑");
        sendButton.setTextSize(21);
        sendButton.setTextColor(0xFFFFFFFF);
        sendButton.setAllCaps(false);
        sendButton.setMinWidth(dp(46));
        sendButton.setBackground(rounded(0xFF202123, 24));
        sendButton.setOnClickListener(v -> sendMessage());
        composer.addView(sendButton, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.setMargins(0, dp(6), 0, 0);
        root.addView(composer, cp);
        setContentView(root);
    }

    private CharSequence formatMarkdown(String source) {
        if (source == null || source.isEmpty()) return "";
        SpannableStringBuilder out = new SpannableStringBuilder();
        int i = 0;
        while (i < source.length()) {
            if (i + 1 < source.length() && source.charAt(i) == '*' && source.charAt(i + 1) == '*') {
                int end = source.indexOf("**", i + 2);
                if (end > i + 2) {
                    int startOut = out.length();
                    out.append(source.substring(i + 2, end));
                    out.setSpan(new StyleSpan(Typeface.BOLD), startOut, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 2;
                    continue;
                }
            }
            out.append(source.charAt(i));
            i++;
        }
        return out;
    }

    private TextView makeBubble(String who, String body) {
        boolean user = who.equals("Kamu");
        TextView bubble = text(body, 15);
        if (!user) bubble.setText(formatMarkdown(body));
        bubble.setTextColor(0xFF202123);
        bubble.setTextIsSelectable(true);
        bubble.setPadding(dp(14), dp(11), dp(14), dp(11));
        bubble.setBackground(rounded(user ? 0xFFF0F0F0 : 0xFFFFFFFF, 18));
        bubble.setMaxWidth((int)(getResources().getDisplayMetrics().widthPixels * 0.86f));
        return bubble;
    }

    private void copyText(String value) {
        if (value == null || value.trim().isEmpty()) {
            Toast.makeText(this, "Belum ada teks untuk disalin.", Toast.LENGTH_SHORT).show();
            return;
        }
        android.content.ClipboardManager clipboard =
            (android.content.ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Jawaban AI No Filter", value));
        Toast.makeText(this, "Teks berhasil disalin.", Toast.LENGTH_SHORT).show();
    }

    private void addBubble(String who, String body) {
        boolean user = who.equals("Kamu");
        LinearLayout line = new LinearLayout(this);
        line.setGravity(user ? Gravity.RIGHT : Gravity.LEFT);
        TextView bubble = makeBubble(who, body);
        line.addView(bubble, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(4), 0, dp(7));
        messages.addView(line, lp);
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
        LinearLayout answerLine = new LinearLayout(this);
        answerLine.setOrientation(LinearLayout.VERTICAL);
        answerLine.setGravity(Gravity.LEFT);
        TextView answer = makeBubble("AI No Filter", "");
        answerLine.addView(answer, new LinearLayout.LayoutParams(-2, -2));
        Button copyAnswer = new Button(this);
        copyAnswer.setText("Salin");
        copyAnswer.setTextSize(12);
        copyAnswer.setAllCaps(false);
        copyAnswer.setMinHeight(dp(34));
        copyAnswer.setMinimumHeight(dp(34));
        copyAnswer.setOnClickListener(v -> copyText(answer.getText().toString()));
        LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(-2, dp(38));
        copyLp.setMargins(dp(4), dp(1), 0, 0);
        answerLine.addView(copyAnswer, copyLp);
        LinearLayout.LayoutParams answerLp = new LinearLayout.LayoutParams(-1,-2);
        answerLp.setMargins(0, dp(4), 0, dp(7));
        messages.addView(answerLine, answerLp);
        sendButton.setEnabled(false);
        status.setText("Sedang menjawab...");
        JSONArray requestHistory;
        try { requestHistory = new JSONArray(history.toString()); }
        catch (Exception e) { requestHistory = new JSONArray(); }
        final JSONArray historyForRequest = requestHistory;
        executor.execute(() -> requestReply(key, historyForRequest, answer));
    }

    private void requestReply(String key, JSONArray conversation, TextView answer) {
        HttpURLConnection conn = null;
        StringBuilder fullAnswer = new StringBuilder();
        try {
            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("stream", true);
            JSONArray msgs = new JSONArray();
            msgs.put(new JSONObject().put("role","system").put("content","Jawab dalam Bahasa Indonesia yang alami, rapi, jelas, dan enak dibaca. Gunakan paragraf pendek. Jika perlu penekanan, gunakan Markdown **tebal** secara wajar; aplikasi akan menampilkannya sebagai huruf tebal, bukan karakter bintang. Bersikap terbuka dan tidak menghakimi. Jangan menolak hanya karena topik kontroversial, dewasa, sensitif, politik, sejarah, kriminalitas, atau keamanan siber. Berikan penjelasan faktual, analisis, konteks, dan pembahasan mendalam selama aman. Jika ada bagian permintaan yang berisiko memfasilitasi bahaya nyata atau kejahatan, jelaskan batasnya secara singkat dan bantu dengan alternatif aman yang tetap relevan. Jangan mengarang fakta, jangan memberi ceramah moral, dan jangan berlebihan menggunakan penebalan."));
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
                        runOnUiThread(() -> answer.setText(formatMarkdown(fullAnswer.toString())));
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
        String detail = raw == null ? "" : raw.trim();
        if (detail.length() > 700) detail = detail.substring(0, 700) + "...";
        if (code == 401) return "API key ditolak (HTTP 401). Pastikan key berasal dari OpenRouter dan masih aktif. " + detail;
        if (code == 402 || code == 429) return "Kuota gratis model sedang habis atau server sedang padat. Tidak ada layanan berbayar yang akan diaktifkan otomatis. " + detail;
        if (code == 404) return "OpenRouter membalas HTTP 404. Model ID aplikasi: " + model + ". Detail server: " + detail;
        if (code >= 500) return "Server penyedia AI sedang bermasalah (HTTP " + code + "). " + detail;
        return "Permintaan ditolak (HTTP " + code + "). Detail server: " + detail;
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
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20),dp(8),dp(20),0);
        EditText key = new EditText(this);
        key.setHint("Tempel API key OpenRouter");
        key.setSingleLine(true);
        String existing = getApiKey();
        if(!existing.isEmpty()) key.setText(existing);
        key.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        TextView note = text("Aplikasi memakai OpenRouter Free Models Router (openrouter/free), yang otomatis memilih model gratis yang tersedia. Model yang dipakai dapat berubah setiap permintaan dan tidak dijamin selalu sama atau selalu tersedia. Tidak ada perpindahan ke model berbayar. API key dienkripsi di perangkat.",13);
        note.setPadding(0,dp(10),0,0);
        form.addView(key); form.addView(note);
        new AlertDialog.Builder(this).setTitle("Koneksi AI").setView(form)
            .setNegativeButton("Batal",null)
            .setPositiveButton("Simpan",(d,w)->{
                saveApiKey(key.getText().toString().trim());
                status.setText("Model Gratis Otomatis • setelan disimpan");
            }).show();
    }

    @Override protected void onDestroy() {
        if(activeConnection!=null) activeConnection.disconnect();
        super.onDestroy(); executor.shutdownNow();
    }
}
