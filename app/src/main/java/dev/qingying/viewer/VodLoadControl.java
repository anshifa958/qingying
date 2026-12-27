package dev.qingying.viewer;

import android.os.SystemClock;
import androidx.media3.common.C;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.LoadControl.Parameters;

/** Keep Media3's allocator and memory limits. The streaming target can change mid-item. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class VodLoadControl extends DefaultLoadControl {
    private final PlaybackBuffer buffer;
    VodLoadControl(PlaybackBuffer buffer){this.buffer=buffer;}

    @Override public boolean shouldContinueLoading(Parameters p){
        return p.bufferedDurationUs<buffer.level().forwardMs*1000L&&super.shouldContinueLoading(p);
    }
    @Override public boolean shouldStartPlayback(Parameters p){
        if(!super.shouldStartPlayback(p))return false;
        PlaybackBuffer.Level level=buffer.level();
        if(!p.rebuffering||level==PlaybackBuffer.Level.NORMAL||p.bufferedDurationUs>=level.resumeMs*1000L*p.playbackSpeed)
            return true;
        // If the connection stays slow, permit the normal resume threshold after 12 seconds.
        if(p.lastRebufferRealtimeMs!=C.TIME_UNSET
                &&SystemClock.elapsedRealtime()-p.lastRebufferRealtimeMs>=PlaybackBuffer.MAX_RECOVERY_MS)return true;
        // Preserve Media3's early-start exception when the byte budget is already exhausted.
        return super.shouldStartPlayback(new Parameters(p.playerId,p.timeline,p.mediaPeriodId,p.playbackPositionUs,
            0,p.playbackSpeed,p.playWhenReady,true,p.targetLiveOffsetUs,p.lastRebufferRealtimeMs));
    }
}
