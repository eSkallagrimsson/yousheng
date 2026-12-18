package com.yousheng.app;

import android.app.Application;

/** 捕获未处理异常并写入本地诊断文件，随后交回系统默认处理器。 */
public class YoushengApp extends Application {

    @Override public void onCreate() {
        super.onCreate();
        Ui.applySavedTheme(this);
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try { Diagnostics.writeCrashSync(getApplicationContext(), throwable); }
            catch (Exception ignored) {}
            if (previous != null) previous.uncaughtException(thread, throwable);
        });
    }
}
