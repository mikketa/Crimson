// Stands for the game's Channel in tools/SoundStage.java: it remembers what OpenAL would be told instead of telling it.
package com.mojang.blaze3d.audio;

import java.util.*;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.world.phys.Vec3;

public class Channel {
    public static final List<Channel> LIVE = Collections.synchronizedList(new ArrayList<>());
    public static final int INITIAL = 0, PLAYING = 1, PAUSED = 2, STOPPED = 3;
    static long made;
    public long id;
    public volatile int state = INITIAL;
    public float volume, pitch, reach = -1.0F;
    public float[] at = new float[3];
    public boolean repeats, relative, streams;
    public Object sound;

    static Channel create() {
        Channel c = new Channel();
        c.id = made++;
        LIVE.add(c);
        return c;
    }

    public static void reset() {
        LIVE.clear();
        made = 0;
    }

    public void destroy() {
        state = STOPPED;
        LIVE.remove(this);
    }

    public void play() { state = PLAYING; }
    public void pause() { if (state == PLAYING) state = PAUSED; }
    public void unpause() { if (state == PAUSED) state = PLAYING; }
    public void stop() { state = STOPPED; }
    public boolean playing() { return state == PLAYING; }
    public boolean stopped() { return state == STOPPED; }
    public void setSelfPosition(Vec3 p) { at = new float[]{(float) p.x, (float) p.y, (float) p.z}; }
    public void setPitch(float value) { pitch = value; }
    public void setLooping(boolean value) { repeats |= value; }
    public void setVolume(float value) { volume = value; }
    public void disableAttenuation() { reach = -1.0F; }
    public void linearAttenuation(float distance) { reach = distance; }
    public void setRelative(boolean value) { relative = value; }
    public void attachStaticBuffer(SoundBuffer buffer) { sound = buffer; }
    public void attachBufferStream(AudioStream stream) {
        sound = stream;
        streams = true;
    }
    public void updateStream() {}
}
