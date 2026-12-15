package com.yexinghe.focusprobe;

import android.app.Activity;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.widget.TextView;

/** Standalone media UID for testing focus and coexistence. Ends automatically. */
public final class Probe extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private AudioFocusRequest request;
    private AudioTrack track;
    private AudioManager manager;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        TextView view = new TextView(this);
        view.setGravity(Gravity.CENTER);
        view.setTextSize(24);
        setContentView(view);
        manager = getSystemService(AudioManager.class);
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
        request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs).setOnAudioFocusChangeListener(change -> {
                    Log.i("FocusProbe","Focus change " + change);
                    if (change < 0) finish();
                }).build();
        int focus = manager.requestAudioFocus(request);
        Log.i("FocusProbe","Focus result " + focus);
        if (focus != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            view.setText("未获得媒体焦点");
            return;
        }
        short[] loop = new short[48000];
        for (int i=0; i<loop.length; ++i) {
            double env = Math.pow(Math.sin(Math.PI*i/loop.length),2);
            loop[i] = (short)(1500*env*Math.sin(2*Math.PI*330*i/loop.length));
        }
        track = new AudioTrack.Builder().setAudioAttributes(attrs)
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(48000)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(loop.length*2).build();
        track.write(loop,0,loop.length);
        track.setLoopPoints(0,loop.length,-1);
        track.play();
        view.setText("已获媒体焦点   /   330 Hz 伴奏测试音\n60 秒后自动结束，按返回键可提前停止");
        handler.postDelayed(this::finish,60000);
    }
    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (track!=null) { track.stop(); track.release(); }
        if (request!=null) manager.abandonAudioFocusRequest(request);
        super.onDestroy();
    }
}
