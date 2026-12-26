package io.github.cwowhappy.familyfinance.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * 定时任务的调度（设计 5.3 节）：打开 {@code @Scheduled} 的支持。 调度线程池设成 2 个线程（GR-26）——默认的调度线程池只有 1
 * 个，一个任务跑得慢会把别的堵在后面。
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class SchedulingConfig {

  /** 调度的线程池：Spring 的定时任务默认找名叫 {@code taskScheduler} 的这个 bean。 */
  @Bean(name = "taskScheduler")
  ThreadPoolTaskScheduler taskScheduler() {
    ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    scheduler.setPoolSize(2);
    return scheduler;
  }
}
