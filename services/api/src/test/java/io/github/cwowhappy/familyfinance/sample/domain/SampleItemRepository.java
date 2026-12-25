package io.github.cwowhappy.familyfinance.sample.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 测试样例用的仓储接口。定义在领域层，表示领域的持久化契约（代码规范 3.9）。 */
public interface SampleItemRepository {

  SampleItem save(SampleItem item);

  Optional<SampleItem> findById(UUID id);

  /** 按状态查询，返回专门加载的聚合。真实的功能里，列表查询应该走不加载聚合的查询接口。 */
  List<SampleItem> findAllByStatus(SampleItemStatus status);
}
