package com.clockalarm.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

import java.io.File;

/** 接 PackageInstaller 的結果：需要使用者確認就打開系統的確認畫面，其他情況提示並清掉暫存的 APK。 */
public class InstallReceiver extends BroadcastReceiver {
    @Override
    @SuppressWarnings("deprecation")
    public void onReceive(Context c, Intent i) {
        int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { c.startActivity(confirm); return; } catch (Exception ignored) {}
            }
            st = PackageInstaller.STATUS_FAILURE;
        }
        File dir = new File(c.getCacheDir(), "update");
        File[] fs = dir.listFiles();
        if (fs != null) for (File f : fs) f.delete();
        if (st == PackageInstaller.STATUS_SUCCESS) return; // 更新成功時 App 會被重新啟動
        String msg = st == PackageInstaller.STATUS_FAILURE_ABORTED ? "已取消更新"
            : "更新失敗：" + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        Toast.makeText(c, msg, Toast.LENGTH_LONG).show();
    }
}
