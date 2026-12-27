package io.github.cwowhappy.familyfinance.bookkeeping.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记需要原始请求正文的 {@code @RequestBody} 参数（设计 1.4 节第 2 步，调整一）： {@link RawBodyCachingAdvice}
 * 只对带这个标记的参数生效——缓存客户端发来的字节、 在 {@code afterBodyRead} 里放进请求属性，Controller 取出来交给应用服务算幂等的指纹。 别的接口不受影响。
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface RecordRawBody {}
