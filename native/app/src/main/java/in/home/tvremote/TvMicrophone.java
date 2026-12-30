package in.home.tvremote;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Log;
import java.util.Arrays;

/** Lends the phone's microphone to the TV: 16-bit mono sound at 8000 samples a second, until you stop talking. */
class TvMicrophone {
    interface Sound { void on(byte[] samples); }
    interface Finished { void on(boolean heard); }

    private static final int RATE = 8000, PACKET = 8192; // the TV may refuse smaller packets
    private static final int LONGEST = 15000, WAIT_FOR_SPEECH = 8000, PAUSE = 1600; // milliseconds
    private volatile Thread running;

    /** Only call with permission to record. Finished runs on the recording thread. */
    @SuppressWarnings("MissingPermission")
    synchronized void start(final Sound sound, final Finished finished) {
        stop();
        Thread t = new Thread(() -> {
            boolean heard = false;
            AudioRecord mic = null;
            try {
                int buffer = Math.max(PACKET * 2, AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT));
                mic = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, buffer);
                mic.startRecording();
                byte[] packet = new byte[PACKET];
                int filled = 0, elapsed = 0, quiet = 0;
                double background = Double.MAX_VALUE;
                while (running == Thread.currentThread() && elapsed < LONGEST) {
                    byte[] part = new byte[RATE / 10 * 2]; // a tenth of a second
                    int n = mic.read(part, 0, part.length);
                    if (n <= 0) throw new IllegalStateException("microphone error " + n);
                    for (int i = 0; i < n; i++) {
                        packet[filled++] = part[i];
                        if (filled == PACKET) { sound.on(packet.clone()); filled = 0; }
                    }
                    elapsed += 100;
                    double loudness = loudness(part, n);
                    background = Math.min(background, Math.max(loudness, 60));
                    if (loudness > Math.max(350, background * 3)) { heard = true; quiet = 0; } else quiet += 100;
                    if (heard ? quiet >= PAUSE : elapsed >= WAIT_FOR_SPEECH) break;
                }
                if (filled > 0) {
                    Arrays.fill(packet, filled, PACKET, (byte) 0);
                    sound.on(packet);
                }
            } catch (RuntimeException e) {
                Log.i("TvRemote", "microphone: " + e);
            } finally {
                if (mic != null) mic.release();
            }
            finished.on(heard);
        }, "tv-microphone");
        running = t;
        t.start();
    }

    void stop() { running = null; }

    private static double loudness(byte[] sound, int length) {
        double sum = 0;
        for (int i = 0; i + 1 < length; i += 2) {
            int v = (short) (sound[i] & 0xff | sound[i + 1] << 8);
            sum += (double) v * v;
        }
        return Math.sqrt(sum / Math.max(1, length / 2));
    }
}
