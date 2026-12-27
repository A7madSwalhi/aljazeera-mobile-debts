package com.aljazeera.debts.products;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditActor;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.audit.AuditValues;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.FieldErrors;
import com.aljazeera.debts.common.TypedText;
import com.aljazeera.debts.products.BrandNamesController.BrandNamesView;
import com.aljazeera.debts.products.BrandNamesRequest.Change;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The other names that find the products of a brand (FR-24). {@link ProductFilter} uses them. */
@Service
class BrandNamesService {

  private final BrandNamesRepository brandNames;
  private final AuditService auditService;

  BrandNamesService(BrandNamesRepository brandNames, AuditService auditService) {
    this.brandNames = brandNames;
    this.auditService = auditService;
  }

  @Transactional(readOnly = true)
  List<BrandNamesView> list() {
    return lines();
  }

  /**
   * All the changes or none. As in the settings, a change of names that are not current is refused.
   */
  @Transactional
  List<BrandNamesView> update(Long actorId, BrandNamesRequest request) {
    FieldErrors errors = new FieldErrors();
    for (int i = 0; i < request.brands().size(); i++) {
      List<String> names = BrandNamesRules.parse(request.brands().get(i).names());
      errors.add("brands[" + i + "].names", BrandNamesRules.check(names));
    }
    errors.throwIfAny();
    brandNames.lockTable();
    request.brands().forEach(change -> save(actorId, change));
    return lines();
  }

  private void save(Long actorId, Change change) {
    String brand = TypedText.clean(change.brand());
    String names = BrandNamesRules.join(BrandNamesRules.parse(change.names()));
    BrandNames saved = brandNames.findByBrand(brand).orElse(null);
    String before = saved == null ? "" : saved.getNames();
    // First, so that a retry after a lost answer succeeds
    if (before.equals(names)) {
      return;
    }
    // A brand without a row is known only from its products
    boolean known = saved != null || brandNames.isUsed(brand);
    if (!known || change.version() != (saved == null ? 0 : saved.getVersion())) {
      throw new ApiException(
          HttpStatus.CONFLICT,
          "BRAND_NAMES_CHANGED",
          "تغيّرت أسماء الشركات بعد أن فتحت الصفحة، ولم يُحفظ تعديلك. اعرض الأسماء الحالية ثم عدّلها.");
    }
    if (saved == null) {
      saved = brandNames.save(new BrandNames(brand, names));
    } else {
      saved.edit(names);
    }
    auditService.record(
        AuditActor.user(actorId),
        AuditAction.UPDATE,
        AuditEntityType.BRAND,
        saved.getId(),
        AuditValues.of("searchNames", before.isEmpty() ? null : before),
        AuditValues.of("searchNames", names.isEmpty() ? null : names));
  }

  private List<BrandNamesView> lines() {
    return brandNames.findLines().stream()
        .map(line ->
            new BrandNamesView(line.getBrand(), line.getNames(), line.getVersion(), line.getUsed()))
        .toList();
  }
}
