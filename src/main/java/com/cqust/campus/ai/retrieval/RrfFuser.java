package com.cqust.campus.ai.retrieval;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reciprocal Rank Fusion：score(d) = Σ 1/(k + rank_i(d))。
 * 同分时优先两路中较小的名次，再按 chunkId 升序，保证结果稳定可复现（P5 评测需要）。
 */
public final class RrfFuser {

    private RrfFuser() {
    }

    public static List<FusedCandidate> fuse(List<Long> vectorIds, List<Long> bm25Ids, int k) {
        if (k <= 0) {
            throw new IllegalArgumentException("RRF 常数 k 必须为正数");
        }
        Map<Long, Mutable> merged = new LinkedHashMap<>();
        for (int i = 0; i < vectorIds.size(); i++) {
            Mutable entry = merged.computeIfAbsent(vectorIds.get(i), Mutable::new);
            entry.vectorRank = i + 1;
            entry.score += 1.0 / (k + i + 1);
        }
        for (int i = 0; i < bm25Ids.size(); i++) {
            Mutable entry = merged.computeIfAbsent(bm25Ids.get(i), Mutable::new);
            entry.bm25Rank = i + 1;
            entry.score += 1.0 / (k + i + 1);
        }
        List<FusedCandidate> result = new ArrayList<>(merged.size());
        for (Mutable entry : merged.values()) {
            result.add(new FusedCandidate(entry.chunkId, entry.vectorRank, entry.bm25Rank, entry.score));
        }
        result.sort(Comparator.comparingDouble(FusedCandidate::rrfScore).reversed()
                .thenComparingInt(c -> Math.min(rankOrMax(c.vectorRank()), rankOrMax(c.bm25Rank())))
                .thenComparingLong(FusedCandidate::chunkId));
        return result;
    }

    private static int rankOrMax(int rank) {
        return rank <= 0 ? Integer.MAX_VALUE : rank;
    }

    private static final class Mutable {
        private final long chunkId;
        private int vectorRank;
        private int bm25Rank;
        private double score;

        private Mutable(long chunkId) {
            this.chunkId = chunkId;
        }
    }
}
