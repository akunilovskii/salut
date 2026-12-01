package com.newtube.mobile.player;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.StreamKey;
import androidx.media3.exoplayer.dash.manifest.AdaptationSet;
import androidx.media3.exoplayer.dash.manifest.DashManifest;
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class PodcastManifests {
    private PodcastManifests() {
    }

    static DashManifest audioOnly(DashManifest manifest) throws Unavailable {
        List<StreamKey> keys = new ArrayList<>();
        for (int i = 0; i < manifest.getPeriodCount(); i++) {
            int previousCount = keys.size();
            List<AdaptationSet> sets = manifest.getPeriod(i).adaptationSets;
            for (int j = 0; j < sets.size(); j++) {
                AdaptationSet set = sets.get(j);
                if (set.type == C.TRACK_TYPE_AUDIO) {
                    for (int k = 0; k < set.representations.size(); k++) {
                        keys.add(new StreamKey(i, j, k));
                    }
                }
            }
            // Dropping a whole period would collapse its duration and move the playhead.
            if (keys.size() == previousCount) {
                throw new Unavailable();
            }
        }
        if (keys.isEmpty()) {
            throw new Unavailable();
        }
        return manifest.copy(keys);
    }

    static HlsMultivariantPlaylist audioOnly(HlsPlaylist playlist) throws Unavailable {
        if (!(playlist instanceof HlsMultivariantPlaylist)) {
            throw new Unavailable();
        }
        HlsMultivariantPlaylist master = (HlsMultivariantPlaylist) playlist;
        List<HlsMultivariantPlaylist.Variant> variants = new ArrayList<>();
        for (HlsMultivariantPlaylist.Rendition audio : master.audios) {
            if (audio.url != null) {
                // The playlist tracker starts with a variant. Promote explicitly separate
                // renditions so the first media playlist it opens is already audio-only.
                variants.add(new HlsMultivariantPlaylist.Variant(audio.url, audio.format,
                        null, null, null, null, null, null));
            }
        }
        for (HlsMultivariantPlaylist.Variant variant : master.variants) {
            String codecs = variant.format.codecs;
            if (variant.audioGroupId == null && variant.videoGroupId == null
                    && variant.format.width == Format.NO_VALUE && variant.format.height == Format.NO_VALUE
                    && codecs != null && !codecs.contains(",")
                    && MimeTypes.isAudio(MimeTypes.getMediaMimeType(codecs))) {
                variants.add(variant);
            }
        }
        if (variants.isEmpty()) {
            throw new Unavailable();
        }
        return new HlsMultivariantPlaylist(master.baseUri, master.tags, variants,
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), null, null, master.hasIndependentSegments,
                master.variableDefinitions, master.sessionKeyDrmInitData);
    }

    static final class Unavailable extends IOException {
        Unavailable() {
            super("No separate audio stream");
        }

        static boolean causedBy(Throwable error) {
            for (Throwable cause = error; cause != null; cause = cause.getCause()) {
                if (cause instanceof Unavailable) {
                    return true;
                }
            }
            return false;
        }
    }
}
