package io.github.cwowhappy.familyfinance.bookkeeping.api;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdvice;

/**
 * 缓存原始请求正文的 advice（设计 1.4 节第 2 步，调整一）：记一笔的幂等指纹要“方法、路径、正文”里的**原始**正文文本， 而 Spring 已经把正文解析成了
 * DTO——应用层不依赖 Jackson、接口层不碰领域层的 {@code RequestFingerprint}（架构规则）， 所以正文文本由这里留下来，Controller
 * 从请求属性里取了交给应用服务。
 *
 * <p>{@code beforeBodyRead} 把 {@code HttpInputMessage} 包成“读的时候顺带缓存全部字节”的包装（{@code
 * RequestBodyAdvice} 的 Javadoc 里就有这个例子的写法），转换器读完之后 {@code afterBodyRead} 把缓存文本放进当前请求的属性。 这样
 * {@code @Valid @RequestBody} 的绑定、Bean Validation 的 422、解析不了的 400 都和别的接口一模一样：校验失败发生在 {@code
 * afterBodyRead} 之后、Controller 之前，缓存无害；正文为空或解析不了时请求走不到 Controller，也用不到缓存。 只对带 {@link RecordRawBody}
 * 标记的参数生效，别的接口不受影响。
 */
@ControllerAdvice
public class RawBodyCachingAdvice implements RequestBodyAdvice {

  /** 缓存的原始正文放进请求属性用的键。 */
  public static final String RAW_BODY_ATTRIBUTE = RawBodyCachingAdvice.class.getName() + ".rawBody";

  @Override
  public boolean supports(
      MethodParameter methodParameter,
      Type targetType,
      Class<? extends HttpMessageConverter<?>> converterType) {
    return methodParameter.hasParameterAnnotation(RecordRawBody.class);
  }

  @Override
  public HttpInputMessage beforeBodyRead(
      HttpInputMessage inputMessage,
      MethodParameter parameter,
      Type targetType,
      Class<? extends HttpMessageConverter<?>> converterType)
      throws IOException {
    return new CachingHttpInputMessage(inputMessage);
  }

  @Override
  public Object afterBodyRead(
      Object body,
      HttpInputMessage inputMessage,
      MethodParameter parameter,
      Type targetType,
      Class<? extends HttpMessageConverter<?>> converterType) {
    // afterBodyRead 收到的就是 beforeBodyRead 返回的包装（Spring Framework 7.0.12 的
    // AbstractMessageConverterMethodArgumentResolver#readWithMessageConverters 里同一局部变量）。
    // 两个“不可能”的分支都不静默：原始正文没留下来，幂等的指纹就会被当空正文算，同一个键的不同请求会拿到第一次的结果
    if (!(inputMessage instanceof CachingHttpInputMessage caching)) {
      throw new IllegalStateException(
          "beforeBodyRead 返回的包装在 afterBodyRead 里不见了，是程序错误：参数 " + parameter.getParameterName());
    }
    if (!(RequestContextHolder.getRequestAttributes()
        instanceof ServletRequestAttributes attributes)) {
      throw new IllegalStateException("当前线程上没有绑着请求，原始正文放不进请求属性，是程序错误");
    }
    attributes.getRequest().setAttribute(RAW_BODY_ATTRIBUTE, caching.cachedText());
    return body;
  }

  @Override
  public Object handleEmptyBody(
      Object body,
      HttpInputMessage inputMessage,
      MethodParameter parameter,
      Type targetType,
      Class<? extends HttpMessageConverter<?>> converterType) {
    // 正文为空（带 required 的 @RequestBody 之后是 400）：没有可缓存的，原样返回
    return body;
  }

  /** 读的时候顺带把全部字节缓存下来的 {@code HttpInputMessage} 包装。 */
  private static final class CachingHttpInputMessage implements HttpInputMessage {

    private final HttpInputMessage delegate;

    private final ByteArrayOutputStream cache = new ByteArrayOutputStream();

    CachingHttpInputMessage(HttpInputMessage delegate) {
      this.delegate = delegate;
    }

    @Override
    public HttpHeaders getHeaders() {
      return delegate.getHeaders();
    }

    @Override
    public InputStream getBody() throws IOException {
      return new FilterInputStream(delegate.getBody()) {
        @Override
        public int read() throws IOException {
          int read = super.read();
          if (read >= 0) {
            cache.write(read);
          }
          return read;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
          int read = super.read(buffer, offset, length);
          if (read > 0) {
            cache.write(buffer, offset, read);
          }
          return read;
        }
      };
    }

    /** 缓存下来的字节按 UTF-8 解码的文本。 */
    String cachedText() {
      return cache.toString(StandardCharsets.UTF_8);
    }
  }
}
