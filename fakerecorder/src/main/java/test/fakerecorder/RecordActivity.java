package test.fakerecorder;

import android.app.Activity;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.TextView;

/** Records from the mic for "seconds" seconds (default 4), then closes. Tests only. */
public class RecordActivity extends Activity {
    private AudioRecord rec;
    private volatile boolean running;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        TextView t = new TextView(this);
        t.setText("Fake Recorder is recording");
        setContentView(t);
        int seconds = getIntent().getIntExtra("seconds", 4);
        int rate = 16000;
        int size = Math.max(AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 4096);
        try {
            rec = new AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size);
            rec.startRecording();
            running = true;
            Log.i("FakeRecorder", "recording, state=" + rec.getRecordingState());
            final byte[] buf = new byte[size];
            new Thread(() -> { while (running) rec.read(buf, 0, buf.length); }).start();
        } catch (Exception e) {
            Log.e("FakeRecorder", "could not record", e);
        }
        new Handler(Looper.getMainLooper()).postDelayed(this::finish, seconds * 1000L);
    }

    @Override
    protected void onDestroy() {
        running = false;
        if (rec != null) {
            try { rec.stop(); } catch (Exception ignored) { }
            rec.release();
        }
        super.onDestroy();
    }
}
