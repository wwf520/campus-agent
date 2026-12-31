package com.cqust.campus.ai.kb;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.loader.FileSystemDocumentLoader;
import dev.langchain4j.data.document.parser.apache.tika.ApacheTikaDocumentParser;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.file.Path;

/**
 * 文档文本抽取：PDF / Word / HTML / TXT（LangChain4j 官方解析器，底层 Apache Tika）。
 * 报告 §2.3.4：解析由 LangChain4j 组件承担，不另建解析框架。
 */
@Component
public class DocumentExtractor {

    public String extract(InputStream inputStream) {
        Document document = new ApacheTikaDocumentParser().parse(inputStream);
        return document.text();
    }

    public String extract(Path path) {
        Document document = FileSystemDocumentLoader.loadDocument(path, new ApacheTikaDocumentParser());
        return document.text();
    }
}
