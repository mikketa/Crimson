// Stands for the game's Listener in tools/SoundStage.java: it keeps the ears without telling OpenAL.
package com.mojang.blaze3d.audio;

public class Listener {
    private ListenerTransform transform = ListenerTransform.INITIAL;

    public void setTransform(ListenerTransform value) { transform = value; }
    public void reset() { transform = ListenerTransform.INITIAL; }
    public ListenerTransform getTransform() { return transform; }
}
