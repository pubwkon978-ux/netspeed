package com.netspeed.app;
import android.animation.ValueAnimator;
import android.app.*;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.util.DisplayMetrics;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;

public class HeadService extends Service {
    static boolean running;
    static Runnable closeCb;   // set by MainActivity: locks the chat when the head is dragged onto the X
    private static HeadService self;
    private static int count;
    private WindowManager wm;
    private View head, target;
    private WindowManager.LayoutParams hp;
    private TextView badge;
    private ValueAnimator anim;
    private boolean near;
    private float downX, downY;
    private int startX, startY, offX, offY;
    private boolean moved;

    static void setCount(int n) {
        count = n;
        new Handler(Looper.getMainLooper()).post(() -> { if (self != null) self.draw(); });
    }

    @Override public IBinder onBind(Intent i) { return null; }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private int[] screen() {
        DisplayMetrics m = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(m);
        return new int[]{m.widthPixels, m.heightPixels};
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel("head", "Chat head", NotificationManager.IMPORTANCE_MIN));
        Notification n = new Notification.Builder(this, "head").setSmallIcon(R.drawable.ic).setContentTitle("NetSpeed is running").build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1, n);
        if (head == null) addHead();
        return START_NOT_STICKY;
    }

    private void addHead() {
        self = this;
        running = true;
        wm = getSystemService(WindowManager.class);

        // the round X at the bottom centre, only visible while the head is being dragged (added first, so the head stays above it)
        FrameLayout t = new FrameLayout(this);
        GradientDrawable tbg = new GradientDrawable();
        tbg.setShape(GradientDrawable.OVAL);
        tbg.setColor(Color.argb(200, 24, 24, 28));
        tbg.setStroke(dp(2), Color.argb(130, 255, 255, 255));
        t.setBackground(tbg);
        TextView xv = new TextView(this);
        xv.setText("\u2715");
        xv.setTextColor(Color.WHITE);
        xv.setTextSize(22);
        xv.setGravity(Gravity.CENTER);
        t.addView(xv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        t.setVisibility(View.INVISIBLE);
        WindowManager.LayoutParams tp = new WindowManager.LayoutParams(dp(64), dp(64),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
        tp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        tp.y = dp(56);
        wm.addView(t, tp);
        target = t;

        FrameLayout box = new FrameLayout(this);
        ImageView img = new ImageView(this);
        img.setImageResource(R.drawable.ic);
        GradientDrawable round = new GradientDrawable();
        round.setShape(GradientDrawable.OVAL);
        round.setColor(Color.WHITE);
        img.setBackground(round);
        img.setClipToOutline(true);
        box.addView(img, new FrameLayout.LayoutParams(dp(58), dp(58), Gravity.BOTTOM | Gravity.START));
        badge = new TextView(this);
        badge.setTextColor(Color.WHITE);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable red = new GradientDrawable();
        red.setColor(Color.rgb(225, 29, 72));
        red.setCornerRadius(dp(11));
        badge.setBackground(red);
        box.addView(badge, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP | Gravity.END));

        hp = new WindowManager.LayoutParams(dp(64), dp(64),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        hp.gravity = Gravity.TOP | Gravity.START;
        hp.x = screen()[0] - dp(64) - dp(2);   // starts on the right edge
        hp.y = dp(160);
        box.setOnTouchListener((v, e) -> {
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN: {
                    if (anim != null) anim.cancel();
                    int[] l = new int[2];
                    head.getLocationOnScreen(l);
                    offX = l[0] - hp.x; offY = l[1] - hp.y;   // window position -> screen position
                    downX = e.getRawX(); downY = e.getRawY(); startX = hp.x; startY = hp.y;
                    moved = false; near = false;
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (!moved && Math.hypot(e.getRawX() - downX, e.getRawY() - downY) > dp(8)) { moved = true; showTarget(true); }
                    if (moved) drag(startX + (int) (e.getRawX() - downX), startY + (int) (e.getRawY() - downY));
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    if (!moved) open(); else release();
                    return true;
                }
                case MotionEvent.ACTION_CANCEL: {
                    if (moved) release();
                    return true;
                }
            }
            return true;
        });
        head = box;
        wm.addView(head, hp);
        draw();
    }

    // follow the finger; close to the X the head is pulled onto it (like Messenger)
    private void drag(int nx, int ny) {
        if (head == null) return;
        int[] tl = new int[2];
        target.getLocationOnScreen(tl);
        int tcx = tl[0] + target.getWidth() / 2, tcy = tl[1] + target.getHeight() / 2;
        int hcx = nx + offX + dp(32), hcy = ny + offY + dp(32);
        double d = Math.hypot(hcx - tcx, hcy - tcy);
        boolean was = near;
        near = near ? d < dp(110) : d < dp(80);
        if (near) { nx += tcx - hcx; ny += tcy - hcy; }
        hp.x = nx; hp.y = ny;
        try { wm.updateViewLayout(head, hp); } catch (Exception ignored) {}
        if (near != was) target.animate().scaleX(near ? 1.3f : 1f).scaleY(near ? 1.3f : 1f).setDuration(120).start();
    }

    private void release() {
        boolean close = near;
        showTarget(false);
        if (close) closeHead(); else dock();
    }

    // never rests in the middle: slide to the left or right edge, whichever is nearer
    private void dock() {
        if (head == null) return;
        int[] s = screen();
        int w = dp(64);
        int tx = hp.x + w / 2 < s[0] / 2 ? dp(2) : s[0] - w - dp(2);
        int ty = Math.max(dp(30), Math.min(hp.y, s[1] - dp(180)));
        animateTo(tx, ty);
    }

    private void animateTo(final int tx, final int ty) {
        final int sx = hp.x, sy = hp.y;
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(220);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(a -> {
            if (head == null) return;
            float f = (Float) a.getAnimatedValue();
            hp.x = sx + (int) ((tx - sx) * f);
            hp.y = sy + (int) ((ty - sy) * f);
            try { wm.updateViewLayout(head, hp); } catch (Exception ignored) {}
        });
        anim.start();
    }

    private void showTarget(boolean on) {
        if (target == null) return;
        target.animate().cancel();
        if (on) {
            target.setScaleX(0.6f); target.setScaleY(0.6f); target.setAlpha(0f);
            target.setVisibility(View.VISIBLE);
            target.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(150).start();
        } else {
            target.animate().alpha(0f).scaleX(1f).scaleY(1f).setDuration(120).withEndAction(() -> {
                if (target != null) target.setVisibility(View.INVISIBLE);
            }).start();
        }
    }

    // dropped on the X: shrink away, lock the chat and stop
    private void closeHead() {
        head.animate().scaleX(0f).scaleY(0f).alpha(0f).setDuration(130).withEndAction(() -> {
            if (closeCb != null) closeCb.run();
            stopSelf();
        }).start();
    }

    private void open() {
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("head", true));
    }

    private void draw() {
        if (badge == null) return;
        badge.setText(count > 99 ? "99+" : String.valueOf(count));
        badge.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (head != null) dock();   // rotated: put the head back on an edge
    }

    @Override public void onTaskRemoved(Intent i) { stopSelf(); }

    @Override public void onDestroy() {
        if (anim != null) anim.cancel();
        try { if (head != null) wm.removeView(head); } catch (Exception ignored) {}
        try { if (target != null) wm.removeView(target); } catch (Exception ignored) {}
        head = null;
        target = null;
        self = null;
        running = false;
        super.onDestroy();
    }
}
