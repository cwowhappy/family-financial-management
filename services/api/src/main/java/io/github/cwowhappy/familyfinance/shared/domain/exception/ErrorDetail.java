package io.github.cwowhappy.familyfinance.shared.domain.exception;

/** 字段级的错误明细：哪个字段、什么问题。 */
public record ErrorDetail(String field, String code, String message) {}
