package com.cqust.campus.ai.guard;

import java.util.List;

/** 引用校验结果：文中引用、命中依据的引用、以及不在检索依据中的可疑引用。 */
public record CitationCheck(List<String> cited, List<String> valid, List<String> invalid) {
}
