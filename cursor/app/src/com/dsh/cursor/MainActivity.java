package com.dsh.cursor;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

/** 只做一件事：拉起 CursorService 后立刻退出，不打扰投影画面。 */
public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(new TextView(this));
        try {
            startService(new Intent(this, CursorService.class));
        } catch (Exception ignored) { }
        finish();
    }
}
