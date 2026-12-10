package com.netspeed.app;
import android.app.*;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;

public class HeadService extends Service {
    static boolean running;
    private static HeadService self;
    private static int count;
    private WindowManager wm;
    private View head;
    private TextView badge;

    static void setCount(int n) {
        count = n;
        new Handler(Looper.getMainLooper()).post(() -> { if (self != null) self.draw(); });
    }

    @Override public IBinder onBind(Intent i) { return null; }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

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

        final WindowManager.LayoutParams p = new WindowManager.LayoutParams(dp(64), dp(64),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        p.x = dp(8);
        p.y = dp(160);
        box.setOnTouchListener(new View.OnTouchListener() {
            float x, y; int px, py; long down; boolean moved;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    x = e.getRawX(); y = e.getRawY(); px = p.x; py = p.y; down = e.getEventTime(); moved = false;
                } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                    if (Math.hypot(e.getRawX() - x, e.getRawY() - y) > dp(8)) moved = true;
                    if (moved) { p.x = px + (int) (e.getRawX() - x); p.y = py + (int) (e.getRawY() - y); wm.updateViewLayout(v, p); }
                } else if (e.getAction() == MotionEvent.ACTION_UP && !moved) {
                    open(e.getEventTime() - down > 700);   // long press closes the head and locks the chat
                }
                return true;
            }
        });
        head = box;
        wm.addView(head, p);
        draw();
    }

    private void open(boolean close) {
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(close ? "close" : "head", true));
        if (close) stopSelf();
    }

    private void draw() {
        if (badge == null) return;
        badge.setText(count > 99 ? "99+" : String.valueOf(count));
        badge.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
    }

    @Override public void onTaskRemoved(Intent i) { stopSelf(); }

    @Override public void onDestroy() {
        if (head != null) wm.removeView(head);
        head = null;
        self = null;
        running = false;
        super.onDestroy();
    }
}
