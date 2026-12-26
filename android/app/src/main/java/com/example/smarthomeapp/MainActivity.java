package com.example.smarthomeapp;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

import android.content.Intent;
import android.os.Handler;

import android.os.Build;
import androidx.core.content.ContextCompat;


public class MainActivity extends AppCompatActivity {
    private static final String TAG = "MainActivity";
    static final String BASE_URL = "http://192.0.2.10";
    private static final String CHANNEL_ID = "ALERT_CHANNEL";


    private static final int NOTIFICATION_PERMISSION_CODE = 1001;

    private TextView temperatureText;
    private TextView humidityText;
    private TextView doorStatus;
    private TextView waterStatus;
    private EditText highThresholdInput, lowThresholdInput;
    private Button setThresholdButton;

    private Button ledButton;
    private Button fanButton;
    private Button lockButton;
    private Button aboutButton;
    private Button manualButton;
    private Button contactButton;

    private boolean isLedOn = false;
    private boolean isFanOn = false;
    private boolean isDoorLocked = false;
    private boolean lastWaterDetected = false;
    private float highThreshold = 30.0f;
    private float lowThreshold = 20.0f;

    private boolean blinkOn = false;

    private Handler updateHandler = new Handler();
    private Handler blinkHandler = new Handler();
    private Runnable updateRunnable;
    private Runnable blinkRunnable;

    private MediaPlayer mediaPlayer;
    private Vibrator vibrator;
    private Button startMonitoringBtn;



    @Override
    protected void onCreate(Bundle savedInstanceState) {

        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        startMonitoringBtn = findViewById(R.id.startMonitoringBtn);

        startMonitoringBtn.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent serviceIntent = new Intent(MainActivity.this, MonitoringService.class);
                ContextCompat.startForegroundService(MainActivity.this, serviceIntent);
                Toast.makeText(MainActivity.this, "Monitoring service started", Toast.LENGTH_SHORT).show();
            }
        });



        temperatureText = findViewById(R.id.temperatureText);
        humidityText   = findViewById(R.id.humidityText);
        doorStatus     = findViewById(R.id.doorStatus);
        waterStatus    = findViewById(R.id.waterStatus);
        
        highThresholdInput = findViewById(R.id.highThresholdInput);
        lowThresholdInput = findViewById(R.id.lowThresholdInput);
        setThresholdButton = findViewById(R.id.setThresholdButton);

        setThresholdButton.setOnClickListener(v -> setThresholds());

        ledButton   = findViewById(R.id.ledButton);
        fanButton   = findViewById(R.id.fanButton);
        lockButton  = findViewById(R.id.lockButton);
        aboutButton   = findViewById(R.id.aboutButton);
        manualButton  = findViewById(R.id.manualButton);
        contactButton = findViewById(R.id.contactButton);

        vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);

        createNotificationChannel();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.POST_NOTIFICATIONS},
                        NOTIFICATION_PERMISSION_CODE);
            }
        }

        ledButton.setText("LED OFF");
        ledButton.setBackgroundColor(ContextCompat.getColor(this, android.R.color.darker_gray));
        fanButton.setText("FAN OFF");
        fanButton.setBackgroundColor(ContextCompat.getColor(this, android.R.color.darker_gray));
        lockButton.setText("Lock Door");
        doorStatus.setText("Door is Unlocked");
        waterStatus.setText("No Water Detected");

        ledButton.setOnClickListener(v -> {
            isLedOn = !isLedOn;
            if (isLedOn) {
                ledButton.setText("LED ON");
                ledButton.setBackgroundColor(ContextCompat.getColor(MainActivity.this, android.R.color.holo_green_light));
                sendCommand("/led?state=on");
            } else {
                ledButton.setText("LED OFF");
                ledButton.setBackgroundColor(ContextCompat.getColor(MainActivity.this, android.R.color.darker_gray));
                sendCommand("/led?state=off");
            }
        });

        fanButton.setOnClickListener(v -> {
            isFanOn = !isFanOn;
            if (isFanOn) {
                fanButton.setText("FAN ON");
                fanButton.setBackgroundColor(ContextCompat.getColor(MainActivity.this, android.R.color.holo_green_light));
                sendCommand("/fan?state=on");
            } else {
                fanButton.setText("FAN OFF");
                fanButton.setBackgroundColor(ContextCompat.getColor(MainActivity.this, android.R.color.darker_gray));
                sendCommand("/fan?state=off");
            }
        });

        lockButton.setOnClickListener(v -> {
            if (isDoorLocked) {
                sendCommand("/door?state=unlock");
                isDoorLocked = false;
                doorStatus.setText("Door is Unlocked");
                lockButton.setText("Lock Door");
            } else {
                sendCommand("/door?state=lock");
                isDoorLocked = true;
                doorStatus.setText("Door is Locked");
                lockButton.setText("Unlock Door");
            }
        });
        
        startMonitoringBtn.setOnClickListener(v -> {
            try {
                Intent serviceIntent = new Intent(MainActivity.this, MonitoringService.class);
                ContextCompat.startForegroundService(MainActivity.this, serviceIntent);
                Toast.makeText(MainActivity.this, "Tried to start service", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(MainActivity.this, "Service start failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });

        setThresholdButton.setOnClickListener(v -> {
            String highInput = highThresholdInput.getText().toString().trim();
            String lowInput = lowThresholdInput.getText().toString().trim();

            if (highInput.isEmpty() || lowInput.isEmpty()) {
                Toast.makeText(MainActivity.this,
                        "Both thresholds are required.",
                        Toast.LENGTH_SHORT).show();
                return;
            }

            float newHigh;
            float newLow;

            try {
                newHigh = Float.parseFloat(highInput);
                newLow = Float.parseFloat(lowInput);
            } catch (NumberFormatException e) {
                Toast.makeText(MainActivity.this,
                        "Invalid input. Please enter valid numbers.",
                        Toast.LENGTH_SHORT).show();
                return;
            }

            if (newHigh <= newLow) {
                Toast.makeText(MainActivity.this,
                        "High threshold must be greater than Low threshold.",
                        Toast.LENGTH_SHORT).show();
                return;
            }

            // Update thresholds
            highThreshold = newHigh;
            lowThreshold = newLow;

            Toast.makeText(MainActivity.this,
                    "Thresholds set - High: " + highThreshold + "°C, Low: " + lowThreshold + "°C",
                    Toast.LENGTH_SHORT).show();
        });


        aboutButton.setOnClickListener(v ->
                Toast.makeText(MainActivity.this,
                        "About: Smart Home App v1.0", Toast.LENGTH_SHORT).show());
        manualButton.setOnClickListener(v ->
                Toast.makeText(MainActivity.this,
                        "User Manual: (placeholder)", Toast.LENGTH_SHORT).show());
        contactButton.setOnClickListener(v ->
                Toast.makeText(MainActivity.this,
                        "Contact: support@example.com", Toast.LENGTH_SHORT).show());

        updateRunnable = new Runnable() {
            @Override
            public void run() {
                new Thread(() -> {
                    final double tempValue;
                    final double humidityValue;
                    final int fanStateValue;
                    final String doorStateResponse;
                    final String waterResponse;
                    final boolean tempSuccess;
                    final boolean doorSuccess;
                    final boolean waterSuccess;

                    double tTemp = 0.0;
                    double tHumidity = 0.0;
                    int tFanState = 0;
                    String tDoor = "";
                    String tWater = "";
                    boolean sTemp = false;
                    boolean sDoor = false;
                    boolean sWater = false;

                    try {
                        URL url = new URL(BASE_URL + "/temperature");
                        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                        conn.setConnectTimeout(5000);
                        conn.setReadTimeout(5000);
                        if (conn.getResponseCode() == 200) {
                            BufferedReader reader = new BufferedReader(
                                    new InputStreamReader(conn.getInputStream()));
                            StringBuilder result = new StringBuilder();
                            String line;
                            while ((line = reader.readLine()) != null) {
                                result.append(line);
                            }
                            reader.close();
                            JSONObject json = new JSONObject(result.toString());
                            tTemp = json.getDouble("temp");
                            tHumidity = json.getDouble("humidity");
                            try {
                                tFanState = json.getInt("fanState");
                            } catch (Exception e) {
                                String fanStr = json.optString("fanState");
                                if (fanStr.equalsIgnoreCase("on") || fanStr.equals("1")) {
                                    tFanState = 1;
                                } else {
                                    tFanState = 0;
                                }
                            }
                            sTemp = true;
                        }
                        conn.disconnect();
                    } catch (Exception e) {
                        Log.e(TAG, "Error fetching /temperature", e);
                    }

                    try {
                        URL url2 = new URL(BASE_URL + "/waterstatus");
                        HttpURLConnection conn2 = (HttpURLConnection) url2.openConnection();
                        conn2.setConnectTimeout(5000);
                        conn2.setReadTimeout(5000);
                        if (conn2.getResponseCode() == 200) {
                            BufferedReader reader2 = new BufferedReader(
                                    new InputStreamReader(conn2.getInputStream()));
                            StringBuilder result2 = new StringBuilder();
                            String line2;
                            while ((line2 = reader2.readLine()) != null) {
                                result2.append(line2);
                            }
                            reader2.close();
                            tWater = result2.toString().trim();
                            sWater = true;
                        }
                        conn2.disconnect();
                    } catch (Exception e) {
                        Log.e(TAG, "Error fetching /waterstatus", e);
                    }

                    try {
                        URL url3 = new URL(BASE_URL + "/doorstatus");
                        HttpURLConnection conn3 = (HttpURLConnection) url3.openConnection();
                        conn3.setConnectTimeout(5000);
                        conn3.setReadTimeout(5000);
                        if (conn3.getResponseCode() == 200) {
                            BufferedReader reader3 = new BufferedReader(
                                    new InputStreamReader(conn3.getInputStream()));
                            StringBuilder result3 = new StringBuilder();
                            String line3;
                            while ((line3 = reader3.readLine()) != null) {
                                result3.append(line3);
                            }
                            reader3.close();
                            tDoor = result3.toString().trim();
                            sDoor = true;
                        }
                        conn3.disconnect();
                    } catch (Exception e) {
                        Log.e(TAG, "Error fetching /doorstatus", e);
                    }

                    // Assign to finals for lambda use
                    tempValue = tTemp;
                    humidityValue = tHumidity;
                    fanStateValue = tFanState;
                    doorStateResponse = tDoor;
                    waterResponse = tWater;
                    tempSuccess = sTemp;
                    doorSuccess = sDoor;
                    waterSuccess = sWater;

                    runOnUiThread(() -> {
                        if (tempSuccess) {
                            temperatureText.setText(String.format("%.1f°C", tempValue));
                            humidityText.setText(String.format("%.1f%%", humidityValue));

                            boolean fanStateOnServer = (fanStateValue == 1);

                            // Synchronize fan state with server
                            if (fanStateOnServer != isFanOn) {
                                isFanOn = fanStateOnServer;
                                if (isFanOn) {
                                    fanButton.setText("FAN ON");
                                    fanButton.setBackgroundColor(ContextCompat.getColor(MainActivity.this, android.R.color.holo_green_light));
                                } else {
                                    fanButton.setText("FAN OFF");
                                    fanButton.setBackgroundColor(ContextCompat.getColor(MainActivity.this, android.R.color.darker_gray));
                                }
                            }

                            // Apply local fan control logic based on High/Low thresholds
                            if (tempValue >= highThreshold && !isFanOn) {
                                isFanOn = true;
                                fanButton.setText("FAN ON");
                                fanButton.setBackgroundColor(ContextCompat.getColor(MainActivity.this, android.R.color.holo_green_light));
                                sendCommand("/fan?state=on");
                                Toast.makeText(MainActivity.this,
                                        "Fan turned ON (temp >= " + highThreshold + "°C)",
                                        Toast.LENGTH_SHORT).show();
                            }
                            else if (tempValue <= lowThreshold && isFanOn) {
                                isFanOn = false;
                                fanButton.setText("FAN OFF");
                                fanButton.setBackgroundColor(ContextCompat.getColor(MainActivity.this, android.R.color.darker_gray));
                                sendCommand("/fan?state=off");
                                Toast.makeText(MainActivity.this,
                                        "Fan turned OFF (temp <= " + lowThreshold + "°C)",
                                        Toast.LENGTH_SHORT).show();
                            }
                        }


                        if (doorSuccess) {
                            if (doorStateResponse.equalsIgnoreCase("locked") || doorStateResponse.equals("1")) {
                                isDoorLocked = true;
                                doorStatus.setText("Door is Locked");
                                lockButton.setText("Unlock Door");
                            } else if (doorStateResponse.equalsIgnoreCase("unlocked") || doorStateResponse.equals("0")) {
                                isDoorLocked = false;
                                doorStatus.setText("Door is Unlocked");
                                lockButton.setText("Lock Door");
                            }
                        }

                        if (waterSuccess) {
                            boolean waterDetectedNow = waterResponse.equals("1");
                            if (waterDetectedNow && !lastWaterDetected) {
                                lastWaterDetected = true;
                                waterStatus.setText("WATER LEAK DETECTED!");
                                startBlinkingWaterAlert();
                                startAlarmSound();
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    vibrator.vibrate(VibrationEffect.createOneShot(1000, VibrationEffect.DEFAULT_AMPLITUDE));
                                } else {
                                    vibrator.vibrate(1000);
                                }
                                showWaterNotification();
                            } else if (!waterDetectedNow && lastWaterDetected) {
                                lastWaterDetected = false;
                                waterStatus.setText("No Water Detected");
                                stopBlinkingWaterAlert();
                                stopAlarmSound();
                            }
                        }
                    });
                }).start();

                updateHandler.postDelayed(this, 3000);
            }
        };

        updateHandler.postDelayed(updateRunnable, 0);
    }

    private void setThresholds() {
        String highStr = highThresholdInput.getText().toString().trim();
        String lowStr = lowThresholdInput.getText().toString().trim();

        if (highStr.isEmpty() || lowStr.isEmpty()) {
            Toast.makeText(this, "Please enter both thresholds.", Toast.LENGTH_SHORT).show();
            return;
        }

        float high = Float.parseFloat(highStr);
        float low = Float.parseFloat(lowStr);

        if (high <= low) {
            Toast.makeText(this, "High threshold must be greater than Low threshold.", Toast.LENGTH_SHORT).show();
            return;
        }

        String url = BASE_URL + "/setThreshold?high=" + high + "&low=" + low;

        new Thread(() -> {
            try {
                URL espUrl = new URL(url);
                HttpURLConnection conn = (HttpURLConnection) espUrl.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(3000);
                conn.setReadTimeout(3000);

                int responseCode = conn.getResponseCode();
                if (responseCode == HttpURLConnection.HTTP_OK) {
                    runOnUiThread(() ->
                            Toast.makeText(this, "Thresholds updated successfully!", Toast.LENGTH_SHORT).show());
                } else {
                    runOnUiThread(() ->
                            Toast.makeText(this, "Failed to update thresholds. Response code: " + responseCode, Toast.LENGTH_SHORT).show());
                }
                conn.disconnect();
            } catch (Exception e) {
                e.printStackTrace();
                runOnUiThread(() ->
                        Toast.makeText(this, "Error connecting to ESP32: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void sendCommand(String endpoint) {
        new Thread(() -> {
            try {
                URL url = new URL(BASE_URL + endpoint);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                int responseCode = conn.getResponseCode();
                conn.disconnect();
                Log.d(TAG, "Sent command " + endpoint + ", response code: " + responseCode);
            } catch (Exception e) {
                Log.e(TAG, "Error sending command " + endpoint, e);
            }
        }).start();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID, "Alerts", NotificationManager.IMPORTANCE_HIGH);
                channel.setDescription("Smart Home Alert Notifications");
                channel.enableLights(true);
                channel.enableVibration(true);
                nm.createNotificationChannel(channel);
            }
        }
    }

    private void showWaterNotification() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .setContentTitle("Water Leak Alert")
                    .setContentText("Water leak detected in your home!")
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true);
            NotificationManagerCompat notificationManager = NotificationManagerCompat.from(this);
            notificationManager.notify(1, builder.build());
        }
    }

    private void startBlinkingWaterAlert() {
        blinkOn = false;
        blinkRunnable = new Runnable() {
            @Override
            public void run() {
                if (!lastWaterDetected) {
                    return;
                }
                blinkOn = !blinkOn;
                if (blinkOn) {
                    waterStatus.setBackgroundColor(ContextCompat.getColor(MainActivity.this, android.R.color.holo_red_light));
                } else {
                    waterStatus.setBackgroundColor(ContextCompat.getColor(MainActivity.this, android.R.color.transparent));
                }
                blinkHandler.postDelayed(this, 500);
            }
        };
        blinkHandler.post(blinkRunnable);
    }

    private void stopBlinkingWaterAlert() {
        blinkHandler.removeCallbacks(blinkRunnable);
        waterStatus.setBackgroundColor(ContextCompat.getColor(this, android.R.color.transparent));
    }

    private void startAlarmSound() {
        if (mediaPlayer == null) {
            try {
                Uri alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
                if (alarmUri == null) {
                    alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                }
                mediaPlayer = new MediaPlayer();
                mediaPlayer.setAudioStreamType(AudioManager.STREAM_ALARM);
                mediaPlayer.setLooping(true);
                mediaPlayer.setDataSource(this, alarmUri);
                mediaPlayer.prepare();
                mediaPlayer.start();
            } catch (Exception e) {
                Log.e(TAG, "Failed to play alarm sound", e);
            }
        }
    }

    private void stopAlarmSound() {
        if (mediaPlayer != null) {
            mediaPlayer.stop();
            mediaPlayer.release();
            mediaPlayer = null;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        updateHandler.removeCallbacks(updateRunnable);
        stopBlinkingWaterAlert();
        stopAlarmSound();
        if (vibrator != null) {
            vibrator.cancel();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == NOTIFICATION_PERMISSION_CODE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                Log.i(TAG, "Notification permission granted.");
            } else {
                Log.w(TAG, "Notification permission denied.");
                Toast.makeText(this,
                        "Notification permission denied – alerts may not appear in the notification tray.",
                        Toast.LENGTH_LONG).show();
            }
        }
    }
}
