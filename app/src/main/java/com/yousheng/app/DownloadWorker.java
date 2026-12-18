package com.yousheng.app;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.json.JSONObject;

/** 后台下载 Worker：WorkManager 负责排队与进程重建后继续执行。 */
public class DownloadWorker extends Worker {

    public DownloadWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull @Override public Result doWork() {
        String json = getInputData().getString(Downloader.KEY_TRACK);
        if (json == null || json.isEmpty()) return Result.failure();
        Track t;
        try {
            t = Track.fromJson(new JSONObject(json));
        } catch (Exception e) {
            return Result.failure(new Data.Builder()
                    .putString(Downloader.KEY_ERROR, "任务数据损坏").build());
        }
        Context ctx = getApplicationContext();
        try {
            Store.prepare(ctx);
            String path = Downloader.downloadNow(ctx, t,
                    percent -> setProgressAsync(new Data.Builder()
                            .putInt(Downloader.KEY_PERCENT, percent).build()));
            Store.addDownload(t, path);
            return Result.success(new Data.Builder()
                    .putString(Downloader.KEY_PATH, path).build());
        } catch (Exception e) {
            if (Downloader.isTransient(e) && getRunAttemptCount() < 4) {
                Diagnostics.log(ctx, "download", t.title + " 网络异常，准备重试：" + e.getMessage());
                return Result.retry();
            }
            String msg = e.getMessage() == null ? "下载失败" : e.getMessage();
            Diagnostics.log(ctx, "download", t.title + " 下载失败：" + msg);
            return Result.failure(new Data.Builder()
                    .putString(Downloader.KEY_ERROR, msg).build());
        }
    }
}
