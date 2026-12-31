package com.cqust.campus.ai.kb;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 条款切分器（报告 §2.3.4：文件—章节—条款三级切分，保留条款号/适用对象/生效时间）。
 * 纯文本规则实现，解析器（LangChain4j + Tika）负责抽取文本。
 */
@Component
public class ClauseChunker {

    private static final Pattern CHAPTER_PATTERN =
            Pattern.compile("^第[一二三四五六七八九十百零〇两\\d]+章[\\s　]*(.*)$");
    private static final Pattern CLAUSE_PATTERN =
            Pattern.compile("^第[一二三四五六七八九十百千零〇两\\d]+条[\\s　]*(.*)$");
    private static final Pattern APPLICABLE_PATTERN =
            Pattern.compile("(?:适用(?:对象|于)|申请对象|面向)[:：]?\\s*([^，。；;\\n]{2,60})");
    private static final Pattern DATE_PATTERN =
            Pattern.compile("(\\d{4})年(\\d{1,2})月(\\d{1,2})日");

    public List<KbChunkDraft> chunk(String text) {
        List<KbChunkDraft> drafts = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return drafts;
        }

        String chapter = null;
        StringBuilder preamble = new StringBuilder();
        Holder holder = new Holder();

        for (String rawLine : text.split("\\R")) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                continue;
            }

            if (CHAPTER_PATTERN.matcher(line).matches()) {
                flush(holder, drafts);
                chapter = line;
                continue;
            }

            Matcher clauseMatcher = CLAUSE_PATTERN.matcher(line);
            if (clauseMatcher.matches()) {
                flush(holder, drafts);
                int clauseEnd = line.indexOf('条') + 1;
                String clauseNo = line.substring(0, clauseEnd);
                String rest = clauseMatcher.group(1);
                holder.start(chapter, clauseNo, titleOf(rest, clauseNo), rest);
                continue;
            }

            if (holder.active()) {
                holder.append(line);
            } else {
                preamble.append(line).append(' ');
            }
        }
        flush(holder, drafts);

        String preambleText = preamble.toString().trim();
        if (preambleText.length() >= 20) {
            drafts.add(0, new KbChunkDraft(null, null, "文件前言", preambleText,
                    extractApplicable(preambleText), extractDate(preambleText)));
        }
        return drafts;
    }

    private void flush(Holder holder, List<KbChunkDraft> drafts) {
        if (!holder.active()) {
            return;
        }
        String content = holder.body.toString().trim();
        if (!content.isEmpty()) {
            drafts.add(new KbChunkDraft(holder.chapter, holder.clauseNo, holder.title, content,
                    extractApplicable(content), extractDate(content)));
        }
        holder.reset();
    }

    private String titleOf(String rest, String clauseNo) {
        String text = rest == null ? "" : rest.trim();
        if (text.isEmpty()) {
            return clauseNo;
        }
        int cut = Math.min(text.length(), 30);
        for (String separator : new String[]{"。", "；", ";"}) {
            int index = text.indexOf(separator);
            if (index > 0) {
                cut = Math.min(cut, index);
            }
        }
        String title = text.substring(0, cut).trim();
        return title.isEmpty() ? clauseNo : title;
    }

    private String extractApplicable(String content) {
        Matcher matcher = APPLICABLE_PATTERN.matcher(content);
        return matcher.find() ? matcher.group(1).trim() : null;
    }

    private LocalDate extractDate(String content) {
        Matcher matcher = DATE_PATTERN.matcher(content);
        if (!matcher.find()) {
            return null;
        }
        try {
            String normalized = matcher.group(1) + "-" + pad(matcher.group(2)) + "-" + pad(matcher.group(3));
            return LocalDate.parse(normalized, DateTimeFormatter.ISO_LOCAL_DATE);
        } catch (Exception e) {
            return null;
        }
    }

    private String pad(String value) {
        return value.length() == 1 ? "0" + value : value;
    }

    private static final class Holder {
        private String chapter;
        private String clauseNo;
        private String title;
        private final StringBuilder body = new StringBuilder();

        void start(String chapter, String clauseNo, String title, String firstLine) {
            this.chapter = chapter;
            this.clauseNo = clauseNo;
            this.title = title;
            body.setLength(0);
            if (firstLine != null && !firstLine.isBlank()) {
                body.append(firstLine.trim());
            }
        }

        void append(String line) {
            if (body.length() > 0) {
                body.append(' ');
            }
            body.append(line);
        }

        boolean active() {
            return clauseNo != null && body.length() > 0;
        }

        void reset() {
            chapter = null;
            clauseNo = null;
            title = null;
            body.setLength(0);
        }
    }
}
