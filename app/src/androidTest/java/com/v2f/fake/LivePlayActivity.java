package com.v2f.fake;
import android.app.Activity; import android.app.Dialog; import android.content.ClipData; import android.content.ClipboardManager; import android.graphics.Color; import android.os.Bundle; import android.view.Gravity; import android.view.View; import android.view.WindowManager; import android.widget.FrameLayout; import android.widget.LinearLayout; import android.widget.TextView;
/** หน้าไลฟ์จำลองแบบ TikTok: ช่องพิมพ์ + ปุ่มแชร์ → แผ่นแชร์มี "คัดลอกลิงก์" */
public class LivePlayActivity extends Activity {
    private TextView t(String s, String d, int bg) { TextView v = new TextView(this); if (s != null) v.setText(s); if (d != null) v.setContentDescription(d); v.setTextColor(Color.WHITE); v.setBackgroundColor(bg); v.setGravity(Gravity.CENTER); return v; }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        final String user = getIntent().getStringExtra("user"); final String mode = getIntent().getStringExtra("mode") == null ? "" : getIntent().getStringExtra("mode");
        FrameLayout f = new FrameLayout(this); f.setBackgroundColor(0xFF5D5F96);
        TextView chat = t("แชร์ LIVE แล้ว", null, 0); FrameLayout.LayoutParams c = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START); c.bottomMargin = 160; f.addView(chat, c);
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
        TextView box = t("พิมพ์...", null, 0x55000000); row.addView(box, new LinearLayout.LayoutParams(0, 60, 1));
        TextView gift = t("G", mode.equals("nolabel") ? null : "ของขวัญ", 0xFFAA3355); gift.setOnClickListener(v -> gift.setText("BAD")); row.addView(gift, new LinearLayout.LayoutParams(40, 50));
        View share = t(">", mode.equals("nolabel") ? null : "แชร์ 3", 0xFF333333); row.addView(share, new LinearLayout.LayoutParams(52, 50));
        f.addView(row, new FrameLayout.LayoutParams(-1, 70, Gravity.BOTTOM));
        share.setOnClickListener(v -> sheet(user, mode));
        setContentView(f);
    }
    private void sheet(String user, String mode) {
        Dialog d = new Dialog(this); LinearLayout l = new LinearLayout(this); l.setBackgroundColor(Color.WHITE);
        TextView a = t("รีโพสต์", null, 0xFF996600), c = t("คัดลอกลิงก์", null, 0xFF3366FF), e = t("Line", null, 0xFF00AA44);
        for (TextView x : new TextView[]{a, c, e}) l.addView(x, new LinearLayout.LayoutParams(0, 120, 1));
        c.setOnClickListener(v -> { if (!mode.equals("nocopy")) ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("x", "มาดูไลฟ์กัน https://www.tiktok.com/@" + user + "/live?_r=1")); d.dismiss(); });
        d.setContentView(l); d.getWindow().setGravity(Gravity.BOTTOM); d.getWindow().setLayout(-1, WindowManager.LayoutParams.WRAP_CONTENT); d.show();
    }
}
