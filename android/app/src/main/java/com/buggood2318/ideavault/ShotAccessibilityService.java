package com.buggood2318.ideavault;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.util.Base64;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;

import java.io.ByteArrayOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 静默截屏无障碍服务（Android 11 / API 30 起支持 takeScreenshot）。
 * 用户在「设置 → 无障碍」里开启一次，之后截图不再弹授权框。
 */
public class ShotAccessibilityService extends AccessibilityService {

    private static volatile ShotAccessibilityService instance;

    public static boolean isReady() {
        return instance != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R;
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null) {
            info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override
    public void onInterrupt() { }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    /**
     * 抓一帧屏幕，返回 JPEG 的 base64（失败返回 null）。
     * 这是同步接口，调用方不要放在主线程。
     */
    public static String captureJpegBase64(int maxWidth, int quality) {
        final ShotAccessibilityService svc = instance;
        if (svc == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null;
        final String[] out = new String[1];
        final CountDownLatch latch = new CountDownLatch(1);
        try {
            svc.takeScreenshot(Display.DEFAULT_DISPLAY, svc.getMainExecutor(),
                new TakeScreenshotCallback() {
                    @Override
                    public void onSuccess(ScreenshotResult result) {
                        HardwareBuffer hb = null;
                        try {
                            hb = result.getHardwareBuffer();
                            Bitmap bmp = Bitmap.wrapHardwareBuffer(hb, result.getColorSpace());
                            if (bmp != null) {
                                Bitmap copy = bmp.copy(Bitmap.Config.ARGB_8888, false);
                                if (copy != null) {
                                    out[0] = toJpegBase64(copy, maxWidth, quality);
                                    copy.recycle();
                                }
                            }
                        } catch (Exception e) {
                            out[0] = null;
                        } finally {
                            if (hb != null) {
                                try { hb.close(); } catch (Exception ignored) { }
                            }
                            latch.countDown();
                        }
                    }

                    @Override
                    public void onFailure(int errorCode) {
                        out[0] = null;
                        latch.countDown();
                    }
                });
            latch.await(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            return null;
        }
        return out[0];
    }

    private static String toJpegBase64(Bitmap src, int maxWidth, int quality) {
        Bitmap bmp = src;
        if (maxWidth > 0 && src.getWidth() > maxWidth) {
            int w = maxWidth;
            int h = Math.max(1, Math.round(src.getHeight() * (maxWidth / (float) src.getWidth())));
            bmp = Bitmap.createScaledBitmap(src, w, h, true);
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, bos);
        if (bmp != src) bmp.recycle();
        return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
    }
}
