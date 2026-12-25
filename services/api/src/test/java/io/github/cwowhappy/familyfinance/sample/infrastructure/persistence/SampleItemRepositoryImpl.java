package io.github.cwowhappy.familyfinance.sample.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.sample.domain.SampleItem;
import io.github.cwowhappy.familyfinance.sample.domain.SampleItemRepository;
import io.github.cwowhappy.familyfinance.sample.domain.SampleItemStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;

/** 测试样例用的仓储实现。具体的技术（Spring Data JPA）只出现在这里。 */
@Repository
class SampleItemRepositoryImpl implements SampleItemRepository {

  private static final Logger log = LoggerFactory.getLogger(SampleItemRepositoryImpl.class);

  private final JpaSampleItems jpa;

  SampleItemRepositoryImpl(JpaSampleItems jpa) {
    this.jpa = jpa;
  }

  @Override
  public SampleItem save(SampleItem item) {
    log.debug("保存 SampleItem：{}", item.getName());
    return jpa.save(item);
  }

  @Override
  public Optional<SampleItem> findById(UUID id) {
    log.debug("按标识查询 SampleItem：{}", id);
    return jpa.findById(id);
  }

  @Override
  public List<SampleItem> findAllByStatus(SampleItemStatus status) {
    log.debug("按状态查询 SampleItem：{}", status);
    return jpa.findAllByStatus(status);
  }
}
