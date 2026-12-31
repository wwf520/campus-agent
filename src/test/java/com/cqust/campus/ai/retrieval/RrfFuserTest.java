package com.cqust.campus.ai.retrieval;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RRF 融合单测：校验 1/(k+rank) 计分、跨路名次合并与稳定排序。
 */
class RrfFuserTest {

    @Test
    void fusesTwoListsByReciprocalRank() {
        List<FusedCandidate> fused = RrfFuser.fuse(List.of(11L, 12L, 13L), List.of(13L, 11L, 14L), 60);

        assertEquals(List.of(11L, 13L, 12L, 14L),
                fused.stream().map(FusedCandidate::chunkId).toList());
        FusedCandidate first = fused.get(0);
        assertEquals(1, first.vectorRank());
        assertEquals(2, first.bm25Rank());
        assertEquals(1.0 / 61 + 1.0 / 62, first.rrfScore(), 1e-9);
        FusedCandidate second = fused.get(1);
        assertEquals(3, second.vectorRank());
        assertEquals(1, second.bm25Rank());
        assertEquals(1.0 / 63 + 1.0 / 61, second.rrfScore(), 1e-9);
    }

    @Test
    void keepsSingleListOrderWhenOtherIsEmpty() {
        List<FusedCandidate> fused = RrfFuser.fuse(List.of(), List.of(5L, 6L), 60);

        assertEquals(List.of(5L, 6L), fused.stream().map(FusedCandidate::chunkId).toList());
        assertEquals(0, fused.get(0).vectorRank());
        assertEquals(1, fused.get(0).bm25Rank());
        assertEquals(1.0 / 61, fused.get(0).rrfScore(), 1e-9);
    }

    @Test
    void returnsEmptyForTwoEmptyLists() {
        assertTrue(RrfFuser.fuse(List.of(), List.of(), 60).isEmpty());
    }
}
