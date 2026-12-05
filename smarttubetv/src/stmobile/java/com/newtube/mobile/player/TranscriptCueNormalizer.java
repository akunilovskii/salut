package com.newtube.mobile.player;

import com.newtube.mobile.player.Media3SourceFactory.TranscriptCue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class TranscriptCueNormalizer {
    private static final long CONTIGUOUS_TOLERANCE_MS = 100;
    private static final Pattern WORD = Pattern.compile("[^\\s\\p{Z}]+");
    private static final Pattern EDGE_PUNCTUATION = Pattern.compile("^\\p{P}+|\\p{P}+$");

    private record Token(String key, int start) {}

    private TranscriptCueNormalizer() {}

    /**
     * Media3 emits timed display snapshots for rolling captions. Their shared trailing/leading
     * text was already visible, so only new words belong to the new snapshot's timestamp.
     */
    static List<TranscriptCue> normalize(List<TranscriptCue> snapshots) {
        var speech = new ArrayList<TranscriptCue>();
        TranscriptCue previous = null;
        List<Token> previousWords = List.of();
        boolean carriedOnly = false;
        for (int i = 0; i < snapshots.size(); i++) {
            TranscriptCue snapshot = snapshots.get(i);
            List<Token> words = words(snapshot.text());
            boolean adjacent = previous != null
                    && snapshot.startMs() <= Math.max(previous.startMs(), previous.endMs()) + CONTIGUOUS_TOLERANCE_MS;
            int shared = adjacent ? overlap(previousWords, words) : 0;
            if (shared > 0 && shared == previousWords.size() && shared == words.size()
                    && !carriedOnly && snapshot.startMs() > previous.startMs()
                    && snapshot.startMs() >= previous.endMs()
                    && !continuesIntoNext(snapshots, i, snapshot, words)) {
                // Independent identical cues at different times can be actual spoken repetition.
                shared = 0;
            }

            carriedOnly = shared == words.size();
            if (!speech.isEmpty() && carriedOnly) {
                int lastIndex = speech.size() - 1;
                TranscriptCue last = speech.get(lastIndex);
                speech.set(lastIndex, new TranscriptCue(last.startMs(), Math.max(last.endMs(), snapshot.endMs()), last.text()));
            } else if (!carriedOnly) {
                String added = snapshot.text().substring(words.get(shared).start());
                int lastIndex = speech.size() - 1;
                if (lastIndex >= 0 && adjacent) {
                    TranscriptCue last = speech.get(lastIndex);
                    if (last.startMs() == snapshot.startMs()) {
                        speech.set(lastIndex, new TranscriptCue(last.startMs(),
                                Math.max(last.endMs(), snapshot.endMs()), last.text() + " " + added));
                        previous = snapshot;
                        previousWords = words;
                        continue;
                    }
                    if (last.endMs() > snapshot.startMs()) {
                        speech.set(lastIndex, new TranscriptCue(last.startMs(), snapshot.startMs(), last.text()));
                    }
                }
                speech.add(new TranscriptCue(snapshot.startMs(), snapshot.endMs(), added));
            }
            previous = snapshot;
            previousWords = words;
        }
        return List.copyOf(speech);
    }

    private static boolean continuesIntoNext(List<TranscriptCue> snapshots, int index,
                                             TranscriptCue snapshot, List<Token> words) {
        if (index + 1 >= snapshots.size()) return false;
        TranscriptCue next = snapshots.get(index + 1);
        if (next.startMs() > Math.max(snapshot.startMs(), snapshot.endMs()) + CONTIGUOUS_TOLERANCE_MS) return false;
        List<Token> nextWords = words(next.text());
        int shared = overlap(words, nextWords);
        return shared > 0 && (shared < words.size() || shared < nextWords.size());
    }

    private static int overlap(List<Token> previous, List<Token> current) {
        // Rolling caption windows are short. Bound the comparison for very large malformed cues.
        for (int count = Math.min(128, Math.min(previous.size(), current.size())); count > 0; count--) {
            int index = 0;
            while (index < count && previous.get(previous.size() - count + index).key().equals(current.get(index).key())) {
                index++;
            }
            if (index == count) return count;
        }
        return 0;
    }

    private static List<Token> words(String text) {
        var result = new ArrayList<Token>();
        var matcher = WORD.matcher(text);
        while (matcher.find()) {
            String word = matcher.group().toLowerCase(Locale.ROOT);
            String key = EDGE_PUNCTUATION.matcher(word).replaceAll("");
            result.add(new Token(key.isEmpty() ? word : key, matcher.start()));
        }
        return result;
    }
}
