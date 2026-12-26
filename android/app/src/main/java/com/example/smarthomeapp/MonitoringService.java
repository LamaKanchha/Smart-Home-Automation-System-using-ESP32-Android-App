package com.example.smarthomeapp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class MonitoringService extends Service {

    private static final String CHANNEL_ID = "SmartHomeAlerts";
    private Handler handler = new Handler();
    private Runnable pollingRunnable;
    private float highThreshold = 30.0f;
    private float lowThreshold = 20.0f;
    private boolean lastFanState = false;
    private boolean lastWaterState = false;

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d("Service", "MonitoringService created");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.d("Service", "onStartCommand called");

        try {
            createNotificationChannel();

            Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                    .setContentTitle("Smart Home Monitoring")
                    .setContentText("Running in background...")
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setCategory(NotificationCompat.CATEGORY_SERVICE)
                    .build();

            startForeground(1, notification);
            Log.d("Service", "Foreground service started OK");

            pollingRunnable = new Runnable() {
                @Override
                public void run() {
                    checkESP32Status();
                    handler.postDelayed(this, 15000); // every 15 seconds
                }
            };
            handler.post(pollingRunnable);

        } catch (Exception e) {
            Log.e("Service", "Error in onStartCommand: " + e.getMessage());
            e.printStackTrace();
            stopSelf();
        }

        return START_STICKY;
    }

    private void checkESP32Status() {
        new Thread(() -> {
            try {
                URL tempUrl = new URL(MainActivity.BASE_URL + "/temperature");
                HttpURLConnection conn = (HttpURLConnection) tempUrl.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(3000);
                conn.setReadTimeout(3000);

                BufferedReader in = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder response = new StringBuilder();
                String line;
                while ((line = in.readLine()) != null) response.append(line);
                in.close();

                String result = response.toString();
                float temp = Float.parseFloat(result.split("\"temp\":")[1].split(",")[0]);
                int fan = Integer.parseInt(result.split("\"fanState\":")[1].split("}")[0]);

                if (temp >= highThreshold && !lastFanState) {
                    showAlert("Temperature Alert", "High temp: " + temp + "°C");
                    lastFanState = true;
                } else if (temp <= lowThreshold && lastFanState) {
                    showAlert("Temperature Normal", "Temp dropped to " + temp + "°C");
                    lastFanState = false;
                }

            } catch (Exception e) {
                Log.e("Service", "Temperature fetch error: " + e.getMessage());
            }

            try {
                URL waterUrl = new URL(MainActivity.BASE_URL + "/waterstatus");
                HttpURLConnection conn = (HttpURLConnection) waterUrl.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(3000);
                conn.setReadTimeout(3000);

                BufferedReader in = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                String response = in.readLine();
                in.close();

                boolean waterDetected = response.equals("1");

                if (waterDetected && !lastWaterState) {
                    showAlert("Water Alert", "Water detected!");
                    lastWaterState = true;
                } else if (!waterDetected && lastWaterState) {
                    lastWaterState = false;
                }

            } catch (Exception e) {
                Log.e("Service", "Water fetch error: " + e.getMessage());
            }
        }).start();
    }

    private void showAlert(String title, String message) {
        Uri soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(message)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setSound(soundUri)
                .setAutoCancel(true);

        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        manager.notify((int) System.currentTimeMillis(), builder.build());
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Smart Home Alerts",
                    NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("Notifications for temperature and water alerts");
            NotificationManager manager = getSystemService(NotificationManager.class);
            manager.createNotificationChannel(channel);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
