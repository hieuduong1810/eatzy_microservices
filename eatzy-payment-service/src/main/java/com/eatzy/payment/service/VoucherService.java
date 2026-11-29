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
                long remaining = (long) voucher.getUsageLimitPerUser() - (usageCount != null ? usageCount : 0L);
                dto.setRemainingUsage((int) Math.max(0, remaining));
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

    @Transactional(readOnly = true)
    public ResVoucherDTO getVoucherByCode(String code) {
        return convertToResVoucherDTO(voucherRepository.findByCode(code).orElse(null));
    }

    @Transactional(readOnly = true)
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
    public ResVoucherDTO createVoucher(Voucher input) throws IdInvalidException {
        if (input.getId() != null) throw new IdInvalidException("New voucher must not contain an ID");
        Voucher voucher = copyValues(input);
        voucher.setRemainingQuantity(voucher.getTotalQuantity());
        validateVoucher(voucher);
        if (voucherRepository.existsByCode(voucher.getCode()))
            throw new IdInvalidException("Voucher code already exists");
        return convertToResVoucherDTO(voucherRepository.save(voucher));
    }

    @Transactional(rollbackFor = Exception.class)
    public ResVoucherDTO createVoucherForAllRestaurants(Voucher input) throws IdInvalidException {
        Voucher voucher = copyValues(input);
        voucher.setId(input.getId());
        voucher.setRestaurantIds(new ArrayList<>());
        return createVoucher(voucher);
    }

    @Transactional(rollbackFor = Exception.class)
    public ResVoucherDTO updateVoucher(Voucher patch) throws IdInvalidException {
        if (patch.getId() == null || patch.getId() <= 0) throw new IdInvalidException("Valid voucher ID required");
        Voucher current = voucherRepository.findLockedById(patch.getId())
                .orElseThrow(() -> new IdInvalidException("Voucher not found"));
        Voucher next = copyValues(current);
        if (patch.getCode() != null) next.setCode(patch.getCode());
        if (patch.getDescription() != null) next.setDescription(patch.getDescription());
        if (patch.getDiscountType() != null) next.setDiscountType(patch.getDiscountType());
        if (patch.getDiscountValue() != null) next.setDiscountValue(patch.getDiscountValue());
        if (patch.getMinOrderValue() != null) next.setMinOrderValue(patch.getMinOrderValue());
        if (patch.getMaxDiscountAmount() != null) next.setMaxDiscountAmount(patch.getMaxDiscountAmount());
        if (patch.getUsageLimitPerUser() != null) next.setUsageLimitPerUser(patch.getUsageLimitPerUser());
        if (patch.getStartDate() != null) next.setStartDate(patch.getStartDate());
        if (patch.getEndDate() != null) next.setEndDate(patch.getEndDate());
        if (patch.getActive() != null) next.setActive(patch.getActive());
        if (patch.getRestaurantIds() != null) next.setRestaurantIds(new ArrayList<>(patch.getRestaurantIds()));
        if (patch.getTotalQuantity() != null && patch.getTotalQuantity() != 0) {
            if (current.getTotalQuantity() == null || current.getRemainingQuantity() == null)
                throw new IdInvalidException("Cannot adjust unlimited or unresolved voucher stock");
            long total = (long) current.getTotalQuantity() + patch.getTotalQuantity();
            long remaining = (long) current.getRemainingQuantity() + patch.getTotalQuantity();
            if (total < 0 || remaining < 0 || total > Integer.MAX_VALUE || remaining > Integer.MAX_VALUE)
                throw new IdInvalidException("Voucher stock adjustment exceeds available quantity or integer range");
            next.setTotalQuantity((int) total); next.setRemainingQuantity((int) remaining);
        }
        validateVoucher(next);
        if (!next.getCode().equals(current.getCode()) && voucherRepository.existsByCode(next.getCode()))
            throw new IdInvalidException("Voucher code already exists");
        // Mutate the managed entity only after the complete proposed state passes validation.
        current.setCode(next.getCode()); current.setDescription(next.getDescription());
        current.setDiscountType(next.getDiscountType()); current.setDiscountValue(next.getDiscountValue());
        current.setMinOrderValue(next.getMinOrderValue()); current.setMaxDiscountAmount(next.getMaxDiscountAmount());
        current.setUsageLimitPerUser(next.getUsageLimitPerUser());
        current.setStartDate(next.getStartDate()); current.setEndDate(next.getEndDate());
        current.setTotalQuantity(next.getTotalQuantity()); current.setRemainingQuantity(next.getRemainingQuantity());
        current.setActive(next.getActive()); current.setRestaurantIds(next.getRestaurantIds());
        return convertToResVoucherDTO(voucherRepository.save(current));
    }

    private Voucher copyValues(Voucher v) {
        return Voucher.builder().code(v.getCode()).description(v.getDescription()).discountType(v.getDiscountType())
                .discountValue(v.getDiscountValue()).minOrderValue(v.getMinOrderValue()).maxDiscountAmount(v.getMaxDiscountAmount())
                .usageLimitPerUser(v.getUsageLimitPerUser()).startDate(v.getStartDate()).endDate(v.getEndDate())
                .totalQuantity(v.getTotalQuantity()).remainingQuantity(v.getRemainingQuantity()).active(v.getActive())
                .restaurantIds(v.getRestaurantIds() == null ? null : new ArrayList<>(v.getRestaurantIds())).build();
    }

    @Transactional(readOnly = true)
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
        if (voucher.getDiscountType() == null || !java.util.Set.of("PERCENTAGE", "FIXED", "FREESHIP").contains(voucher.getDiscountType()))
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
                || voucher.getRestaurantIds().stream().distinct().count() != voucher.getRestaurantIds().size()
                || voucher.getRestaurantIds().stream().anyMatch(id -> id == null || id <= 0)))
            throw new IdInvalidException("Invalid restaurant IDs");
        if (voucher.getActive() == null) voucher.setActive(true);
    }

    @Transactional
    public Voucher findVoucherEntityById(Long id) {
        return voucherRepository.findById(id).orElse(null);
    }
}
