package io.github.cwowhappy.familyfinance.support;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import java.util.List;
import org.slf4j.LoggerFactory;

/**
 * 捕获根 logger 的日志事件：挂上一个 {@link ListAppender} 发请求，断言这期间的日志里没有不该出现的内容 （口令、令牌，安全与隐私规范第 6 章）。用
 * try-with-resources，用例结束自动摘掉；{@code events()} 非空的断言防“空捕获假通过”。
 */
public final class TestLogs implements AutoCloseable {

  private final Logger rootLogger;

  private final ListAppender<ILoggingEvent> appender;

  private final List<ILoggingEvent> events;

  private TestLogs() {
    this.rootLogger = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    this.appender = new ListAppender<>();
    // appender 有自己的列表，让它直接用这里的列表，事件随取随有
    this.events = appender.list;
    this.appender.start();
    this.rootLogger.addAppender(this.appender);
  }

  /** 开始捕获根 logger 的日志。 */
  public static TestLogs capturing() {
    return new TestLogs();
  }

  /** 捕获到的事件。 */
  public List<ILoggingEvent> events() {
    return events;
  }

  /** 日志事件的内容：消息和异常的文字，断言“没有出现”时两处都要看。 */
  public static String textOf(ILoggingEvent event) {
    StringBuilder text = new StringBuilder(event.getFormattedMessage());
    IThrowableProxy throwable = event.getThrowableProxy();
    if (throwable != null) {
      text.append(throwable.getClassName()).append(throwable.getMessage());
    }
    return text.toString();
  }

  @Override
  public void close() {
    rootLogger.detachAppender(appender);
    appender.stop();
  }
}
