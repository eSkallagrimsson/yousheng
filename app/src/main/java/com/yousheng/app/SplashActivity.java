package com.yousheng.app;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

/** 启动页：把曲库打开、旧数据迁移、Cookie 载入放到后台线程，避免首次启动阻塞主线程。 */
public class SplashActivity extends AppCompatActivity {

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_splash);
        new Thread(() -> {
            try {
                Store.prepare(getApplicationContext());
                Relays.init(getApplicationContext());
            } catch (Exception ignored) {
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                startActivity(new Intent(this, MainActivity.class));
                finish();
            });
        }).start();
    }
}
