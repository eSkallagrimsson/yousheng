package com.yousheng.app;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

/** 后台账号同步 Worker：定时把已登录平台的收藏/歌单/历史拉进来。 */
public class SyncWorker extends Worker {

    public SyncWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull @Override public Result doWork() {
        Context ctx = getApplicationContext();
        try {
            Store.prepare(ctx);
            String report = SyncCenter.syncAllNow();
            ctx.getSharedPreferences("yousheng", Context.MODE_PRIVATE).edit()
                    .putLong("last_sync_ms", System.currentTimeMillis())
                    .putString("last_sync_report", report)
                    .apply();
            return Result.success(new Data.Builder().putString("report", report).build());
        } catch (Exception e) {
            Diagnostics.log(ctx, "sync", "后台同步异常：" + e);
            return Result.retry();
        }
    }
}
