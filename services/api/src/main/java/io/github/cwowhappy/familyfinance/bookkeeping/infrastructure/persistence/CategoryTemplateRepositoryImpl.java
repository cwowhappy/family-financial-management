package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateView;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/**
 * 预置分类种子表仓储的实现。具体的技术（Spring Data JPA）只出现在这里。
 *
 * <p>种子表由迁移写入（V0007），应用只读不写，所以只有查询。
 */
@Repository
class CategoryTemplateRepositoryImpl implements CategoryTemplateRepository {

  private final JpaCategoryTemplates jpa;

  CategoryTemplateRepositoryImpl(JpaCategoryTemplates jpa) {
    this.jpa = jpa;
  }

  @Override
  public List<CategoryTemplateView> findAllOrdered() {
    return jpa.findAllOrdered();
  }

  @Override
  public Optional<CategoryTemplateView> findById(UUID id) {
    return jpa.findViewById(id);
  }
}
