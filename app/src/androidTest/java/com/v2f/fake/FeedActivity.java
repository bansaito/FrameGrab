package com.v2f.fake;
import android.app.Activity; import android.os.Bundle; import android.widget.TextView;
/** หน้าฟีดธรรมดา (ไม่ใช่ไลฟ์) */
public class FeedActivity extends Activity {
    @Override protected void onCreate(Bundle b) { super.onCreate(b); TextView t = new TextView(this); t.setText("feed"); setContentView(t); }
}
