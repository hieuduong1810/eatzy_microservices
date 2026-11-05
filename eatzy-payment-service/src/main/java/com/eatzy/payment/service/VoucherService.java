package com.eatzy.payment.service;

import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.payment.designpattern.adapter.AuthServiceClient;
import com.eatzy.payment.designpattern.adapter.OrderServiceClient;
import com.eatzy.payment.domain.Voucher;
import com.eatzy.payment.dto.response.ResVoucherDTO;
import com.eatzy.payment.repository.VoucherRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class VoucherService {
    private final VoucherRepository voucherRepository;
    private final OrderServiceClient orderServiceClient;
    private final AuthServiceClient authServiceClient;
    private final com.eatzy.payment.repository.VoucherReservationRepository reservations;

    public VoucherService(VoucherRepository voucherRepository,
            OrderServiceClient orderServiceClient,
            AuthServiceClient authServiceClient, com.eatzy.payment.repository.VoucherReservationRepository reservations) {
        this.voucherRepository = voucherRepository;
        this.orderServiceClient = orderServiceClient;
        this.authServiceClient = authServiceClient;
        this.reservations = reservations;
    }

    private Long getCurrentUserId() {
        try {
            return SecurityUtils.getCurrentUserId();
        } catch (Exception e) {
            // Return null if user not authenticated
            return null;
        }
    }

    public ResVoucherDTO convertToResVoucherDTO(Voucher voucher) {
        return convertToResVoucherDTO(voucher, null);
    }

    public ResVoucherDTO convertToResVoucherDTO(Voucher voucher, Long userId) {
        if (voucher == null)
            return null;
        ResVoucherDTO dto = new ResVoucherDTO();
        dto.setId(voucher.getId());
        dto.setCode(voucher.getCode());
        dto.setDescription(voucher.getDescription());
        dto.setDiscountType(voucher.getDiscountType());
        dto.setDiscountValue(voucher.getDiscountValue());
        dto.setMinOrderValue(voucher.getMinOrderValue());
        dto.setMaxDiscountAmount(voucher.getMaxDiscountAmount());
        dto.setUsageLimitPerUser(voucher.getUsageLimitPerUser());
        dto.setStartDate(voucher.getStartDate());
        dto.setEndDate(voucher.getEndDate());
        dto.setTotalQuantity(voucher.getTotalQuantity());
        dto.setRemainingQuantity(voucher.getRemainingQuantity());
        dto.setActive(voucher.getActive());

        if (userId == null) {
            userId = getCurrentUserId();
        }

        if (userId != null && voucher.getUsageLimitPerUser() != null) {
            try {
                Long usageCount = countUsage(userId, voucher.getId());
                int remaining = voucher.getUsageLimitPerUser() - (usageCount != null ? usageCount.intValue() : 0);
                dto.setRemainingUsage(Math.max(0, remaining));
            } catch (Exception e) {
                throw new IllegalStateException("Voucher usage is temporarily unavailable", e);
            }
        } else if (voucher.getUsageLimitPerUser() != null) {
            dto.setRemainingUsage(voucher.getUsageLimitPerUser());
        } else {
            dto.setRemainingUsage(null);
        }

        if (voucher.getRestaurantIds() != null && !voucher.getRestaurantIds().isEmpty()) {
            List<ResVoucherDTO.RestaurantSummary> restaurantDTOs = voucher.getRestaurantIds().stream()
                    .map(rId -> {
                        ResVoucherDTO.RestaurantSummary rs = new ResVoucherDTO.RestaurantSummary();
                        rs.setId(rId);
                        // Due to performance, we don't fetch every restaurant name.
                        rs.setName("Restaurant " + rId);
                        return rs;
                    }).collect(Collectors.toList());
            dto.setRestaurants(restaurantDTOs);
        }

        return dto;
    }

    @Transactional
    public ResVoucherDTO getVoucherById(Long id) {
        Voucher voucher = voucherRepository.findById(id).orElse(null);
        return convertToResVoucherDTO(voucher);
    }

    public ResVoucherDTO getVoucherByCode(String code) {
        return convertToResVoucherDTO(voucherRepository.findByCode(code).orElse(null));
    }

    public List<ResVoucherDTO> getVouchersByRestaurantId(Long restaurantId) throws IdInvalidException {
        Long customerId = getCurrentUserId();
        if (customerId == null) {
            throw new IdInvalidException("User not authenticated or not found");
        }

        List<Voucher> vouchers = voucherRepository.findAvailableVouchersForOrder(restaurantId, Instant.now());

        return vouchers.stream()
                .filter(voucher -> voucher.getActive() != null && voucher.getActive())
                .map(v -> convertToResVoucherDTO(v, customerId))
                .filter(v -> v.getRemainingUsage() == null || v.getRemainingUsage() > 0)
                .collect(Collectors.toList());
    }

    @Transactional(rollbackFor = Exception.class)
    public ResVoucherDTO createVoucher(Voucher voucher) throws IdInvalidException {
        if (voucher.getId() != null) throw new IdInvalidException("New voucher must not contain an ID");
        validateVoucher(voucher);
        if (voucherRepository.existsByCode(voucher.getCode())) {
            throw new IdInvalidException("Voucher code already exists: " + voucher.getCode());
        }
        if (voucher.getTotalQuantity() != null) {
            voucher.setRemainingQuantity(voucher.getTotalQuantity());
        }
        Voucher savedVoucher = voucherRepository.save(voucher);
        return convertToResVoucherDTO(savedVoucher);
    }

    @Transactional(rollbackFor = Exception.class)
    public ResVoucherDTO createVoucherForAllRestaurants(Voucher voucher) throws IdInvalidException {
        if (voucher.getId() != null) throw new IdInvalidException("New voucher must not contain an ID");
        validateVoucher(voucher);
        if (voucherRepository.existsByCode(voucher.getCode())) {
            throw new IdInvalidException("Voucher code already exists");
        }
        if (voucher.getTotalQuantity() != null) {
            voucher.setRemainingQuantity(voucher.getTotalQuantity());
        }
        // Empty means all restaurants
        voucher.setRestaurantIds(new ArrayList<>());
        Voucher savedVoucher = voucherRepository.save(voucher);
        return convertToResVoucherDTO(savedVoucher);
    }

    @Transactional(rollbackFor = Exception.class)
    public ResVoucherDTO updateVoucher(Voucher voucher) throws IdInvalidException {
        Voucher currentVoucher = voucherRepository.findLockedById(voucher.getId())
                .orElseThrow(() -> new IdInvalidException("Voucher not found with id: " + voucher.getId()));

        if (voucher.getCode() != null && !voucher.getCode().equals(currentVoucher.getCode())) {
            if (voucher.getId() != null) throw new IdInvalidException("New voucher must not contain an ID");
        validateVoucher(voucher);
        if (voucherRepository.existsByCode(voucher.getCode())) {
                throw new IdInvalidException("Voucher code already exists");
            }
            currentVoucher.setCode(voucher.getCode());
        }

        if (voucher.getDescription() != null)
            currentVoucher.setDescription(voucher.getDescription());
        if (voucher.getDiscountType() != null)
            currentVoucher.setDiscountType(voucher.getDiscountType());
        if (voucher.getDiscountValue() != null)
            currentVoucher.setDiscountValue(voucher.getDiscountValue());
        if (voucher.getMinOrderValue() != null)
            currentVoucher.setMinOrderValue(voucher.getMinOrderValue());
        if (voucher.getMaxDiscountAmount() != null)
            currentVoucher.setMaxDiscountAmount(voucher.getMaxDiscountAmount());
        if (voucher.getUsageLimitPerUser() != null)
            currentVoucher.setUsageLimitPerUser(voucher.getUsageLimitPerUser());
        if (voucher.getStartDate() != null)
            currentVoucher.setStartDate(voucher.getStartDate());
        if (voucher.getEndDate() != null)
            currentVoucher.setEndDate(voucher.getEndDate());

        if (voucher.getTotalQuantity() != null) {
            Integer quantityChange = voucher.getTotalQuantity();
            if (quantityChange > 0) {
                currentVoucher.setTotalQuantity((currentVoucher.getTotalQuantity() == null ? 0 : currentVoucher.getTotalQuantity()) + quantityChange);
                currentVoucher.setRemainingQuantity(
                        (currentVoucher.getRemainingQuantity() != null ? currentVoucher.getRemainingQuantity() : 0)
                                + quantityChange);
            } else if (quantityChange < 0) {
                Integer absChange = Math.abs(quantityChange);
                Integer currentRemaining = currentVoucher.getRemainingQuantity() != null
                        ? currentVoucher.getRemainingQuantity()
                        : 0;
                if (currentRemaining >= absChange) {
                    currentVoucher.setTotalQuantity((currentVoucher.getTotalQuantity() == null ? 0 : currentVoucher.getTotalQuantity()) + quantityChange);
                    currentVoucher.setRemainingQuantity(currentRemaining + quantityChange);
                } else {
                    throw new IdInvalidException("Cannot reduce quantity. Only " + currentRemaining + " remaining");
                }
            }
        }

        if (voucher.getRestaurantIds() != null) {
            currentVoucher.setRestaurantIds(voucher.getRestaurantIds());
        }

        if (voucher.getActive() != null) currentVoucher.setActive(voucher.getActive());
        validateVoucher(currentVoucher);
        Voucher savedVoucher = voucherRepository.save(currentVoucher);
        return convertToResVoucherDTO(savedVoucher);
    }

    public ResultPaginationDTO getAllVouchers(Specification<Voucher> spec, Pageable pageable) {
        Page<Voucher> page = voucherRepository.findAll(spec, pageable);
        ResultPaginationDTO result = new ResultPaginationDTO();
        ResultPaginationDTO.Meta meta = new ResultPaginationDTO.Meta();
        meta.setPage(pageable.getPageNumber() + 1);
        meta.setPageSize(pageable.getPageSize());
        meta.setTotal(page.getTotalElements());
        meta.setPages(page.getTotalPages());
        result.setMeta(meta);
        result.setResult(page.getContent().stream().map(this::convertToResVoucherDTO).collect(Collectors.toList()));
        return result;
    }

    @Transactional
    public void decrementVoucherQuantity(List<Long> voucherIds) {
        if (voucherIds == null || voucherIds.isEmpty())
            return;

        for (Long voucherId : voucherIds) {
            Voucher voucher = voucherRepository.findById(voucherId).orElse(null);
            if (voucher != null && voucher.getRemainingQuantity() != null && voucher.getRemainingQuantity() > 0) {
                voucher.setRemainingQuantity(voucher.getRemainingQuantity() - 1);
                voucherRepository.save(voucher);
                // System log equivalent to eatzy_backend log
                System.out.println("Áp dụng voucher " + voucher.getCode() + " - Số lượng còn lại: "
                        + voucher.getRemainingQuantity());
            }
        }
    }

    @Transactional
    public void deleteVoucher(Long id) {
        Voucher voucher = voucherRepository.findLockedById(id).orElseThrow(() -> new IllegalArgumentException("Voucher not found"));
        // Preserve the reservation audit trail. Existing orders may still need compensation.
        voucher.setActive(false);
    }

    public long countUsage(Long customerId, Long voucherId) {
        return reservations.countByVoucherIdAndCustomerIdAndActiveTrue(voucherId, customerId);
    }

    private void validateVoucher(Voucher voucher) throws IdInvalidException {
        if (voucher.getCode() == null || voucher.getCode().isBlank() || voucher.getCode().length() > 100)
            throw new IdInvalidException("Voucher code is required and must be at most 100 characters");
        if (!java.util.Set.of("PERCENTAGE", "FIXED", "FREESHIP").contains(voucher.getDiscountType()))
            throw new IdInvalidException("Unsupported discount type");
        if (voucher.getDiscountValue() == null || voucher.getDiscountValue().signum() < 0
                || ("PERCENTAGE".equals(voucher.getDiscountType()) && voucher.getDiscountValue().compareTo(new java.math.BigDecimal("100")) > 0))
            throw new IdInvalidException("Invalid voucher discount");
        for (java.math.BigDecimal value : java.util.Arrays.asList(voucher.getDiscountValue(), voucher.getMinOrderValue(), voucher.getMaxDiscountAmount())) {
            if (value != null && (value.signum() < 0 || value.compareTo(new java.math.BigDecimal("99999999.99")) > 0 || value.stripTrailingZeros().scale() > 2))
                throw new IdInvalidException("Voucher amounts must be nonnegative with at most two decimal places");
        }
        if (voucher.getTotalQuantity() != null && voucher.getTotalQuantity() < 0
                || voucher.getRemainingQuantity() != null && voucher.getRemainingQuantity() < 0
                || voucher.getUsageLimitPerUser() != null && voucher.getUsageLimitPerUser() <= 0)
            throw new IdInvalidException("Invalid voucher quantity or usage limit");
        if (voucher.getStartDate() != null && voucher.getEndDate() != null && voucher.getStartDate().isAfter(voucher.getEndDate()))
            throw new IdInvalidException("Voucher start date must precede end date");
        if (voucher.getRestaurantIds() != null && (voucher.getRestaurantIds().size() > 1000
                || voucher.getRestaurantIds().stream().anyMatch(id -> id == null || id <= 0)))
            throw new IdInvalidException("Invalid restaurant IDs");
        if (voucher.getActive() == null) voucher.setActive(true);
    }

    @Transactional
    public Voucher findVoucherEntityById(Long id) {
        return voucherRepository.findById(id).orElse(null);
    }
}
