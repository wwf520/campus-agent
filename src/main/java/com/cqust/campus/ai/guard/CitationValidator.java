package com.cqust.campus.ai.guard;

import com.cqust.campus.ai.retrieval.HybridHit;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 三层幻觉抑制之第三层：引用校验（P2-08）。
 * 抽取回答中的 [第X条]/[前言] 引用，与本次检索依据比对，标出无依据引用供纠正与审计。
 */
@Component
public class CitationValidator {

    private static final Pattern CITATION_PATTERN =
            Pattern.compile("\\[(第[一二三四五六七八九十百零〇\\d]+条|前言)]");

    public CitationCheck validate(String answer, List<HybridHit> hits) {
        Set<String> validSet = hits == null ? Set.of() : hits.stream()
                .map(hit -> hit.clauseNo() == null || hit.clauseNo().isBlank() ? "前言" : hit.clauseNo())
                .collect(Collectors.toSet());
        Set<String> cited = new LinkedHashSet<>();
        if (answer != null) {
            Matcher matcher = CITATION_PATTERN.matcher(answer);
            while (matcher.find()) {
                cited.add(matcher.group(1));
            }
        }
        List<String> valid = new ArrayList<>();
        List<String> invalid = new ArrayList<>();
        for (String citation : cited) {
            if (validSet.contains(citation)) {
                valid.add(citation);
            } else {
                invalid.add(citation);
            }
        }
        return new CitationCheck(new ArrayList<>(cited), valid, invalid);
    }
}
