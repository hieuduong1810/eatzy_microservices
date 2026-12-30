package com.eatzy.interaction.service;

import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.security.StoreRight;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.interaction.designpattern.adapter.AuthServiceClient;
import com.eatzy.interaction.designpattern.adapter.OrderServiceClient;
import com.eatzy.interaction.designpattern.adapter.RestaurantServiceClient;
import com.eatzy.interaction.designpattern.event.KafkaProducerService;
import com.eatzy.interaction.domain.Review;
import com.eatzy.interaction.dto.request.ReqReviewCreateDTO;
import com.eatzy.interaction.dto.request.ScoringEventDTO;
import com.eatzy.interaction.dto.response.ResReviewDTO;
import com.eatzy.interaction.repository.ReviewRepository;

import feign.FeignException;

import lombok.extern.slf4j.Slf4j;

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

@Service
@Slf4j
public class ReviewService {
    private final ReviewRepository reviewRepository;
    private final AuthServiceClient authServiceClient;
    private final OrderServiceClient orderServiceClient;
    private final RestaurantServiceClient restaurantServiceClient;
    private final UserScoringService userScoringService;
    private final KafkaProducerService kafkaProducerService;

    public ReviewService(
            ReviewRepository reviewRepository,
            AuthServiceClient authServiceClient,
            OrderServiceClient orderServiceClient,
            RestaurantServiceClient restaurantServiceClient,
            UserScoringService userScoringService,
            KafkaProducerService kafkaProducerService) {
        this.reviewRepository = reviewRepository;
        this.authServiceClient = authServiceClient;
        this.orderServiceClient = orderServiceClient;
        this.restaurantServiceClient = restaurantServiceClient;
        this.userScoringService = userScoringService;
        this.kafkaProducerService = kafkaProducerService;
    }

    private Map<String, Object> extractData(Map<String, Object> response) {
        if (response == null) return null;
        if (response.containsKey("result") && response.get("result") instanceof Map) {
            return (Map<String, Object>) response.get("result");
        } else if (response.containsKey("data") && response.get("data") instanceof Map) {
            return (Map<String, Object>) response.get("data");
        }
        return response;
    }

    public ResReviewDTO convertToDTO(Review review) {
        return review == null ? null : convertBatch(List.of(review)).get(0);
    }

    private ResReviewDTO basicDTO(Review review) {
        if (review == null) {
            return null;
        }
        ResReviewDTO dto = new ResReviewDTO();
        dto.setId(review.getId());
        dto.setReviewTarget(review.getReviewTarget());
        dto.setTargetName(review.getTargetName());
        dto.setRating(review.getRating());
        dto.setComment(review.getComment());
        dto.setReply(review.getReply());
        dto.setCreatedAt(review.getCreatedAt());

        if (review.getOrderId() != null) {
            ResReviewDTO.Order orderDTO = new ResReviewDTO.Order();
            orderDTO.setId(review.getOrderId());
            dto.setOrder(orderDTO);
        }

        return dto;
    }

    /**
     * Names are display data: preserve the existing null-customer fallback, without per-row RPCs.
     */
    private List<ResReviewDTO> convertBatch(List<Review> reviews) {
        if (reviews.isEmpty()) return List.of();
        var ids =
                reviews.stream()
                        .map(Review::getCustomerId)
                        .filter(id -> id != null && id > 0)
                        .distinct()
                        .toList();
        Map<Long, com.eatzy.common.dto.UserDisplay> names = new java.util.HashMap<>();
        for (int start = 0; start < ids.size(); start += 100) {
            var batch = ids.subList(start, Math.min(start + 100, ids.size()));
            try {
                var users = authServiceClient.getUserDisplay(batch);
                if (users != null)
                    for (var user : users) {
                        if (user != null && batch.contains(user.id())) names.put(user.id(), user);
                    }
            } catch (FeignException ex) {
                // A failed display batch does not trigger an unbounded full-user fallback.
                io.micrometer.core.instrument.Metrics.counter("eatzy.review.display.failures")
                        .increment();
            }
        }
        return reviews.stream()
                .map(
                        review -> {
                            var dto = basicDTO(review);
                            var user = names.get(review.getCustomerId());
                            if (user != null) {
                                var customer = new ResReviewDTO.User();
                                customer.setId(user.id());
                                customer.setName(user.name());
                                dto.setCustomer(customer);
                            }
                            return dto;
                        })
                .toList();
    }

    public ResReviewDTO getReviewById(Long id) {
        Optional<Review> reviewOpt = this.reviewRepository.findById(id);
        return convertToDTO(reviewOpt.orElse(null));
    }

    public List<ResReviewDTO> getReviewsByCustomerId(Long customerId) throws IdInvalidException {
        requireCustomerRead(customerId);
        return legacyResult(
                reviewRepository.findByCustomerId(customerId, legacyLimit()),
                "customer/" + customerId + "/paginated");
    }

    private void requireCustomerRead(Long customerId) throws IdInvalidException {
        requirePositiveId(customerId);
        if (!admin() && !java.util.Objects.equals(SecurityUtils.getCurrentUserId(), customerId))
            denied();
    }

    public List<ResReviewDTO> getReviewsByOrderId(Long orderId) throws IdInvalidException {
        requireOrderRead(orderId);
        return legacyResult(
                reviewRepository.findByOrderId(orderId, legacyLimit()),
                "order/" + orderId + "/paginated");
    }

    private void requireOrderRead(Long orderId) throws IdInvalidException {
        requirePositiveId(orderId);
        if (!admin()) {
            Long actor = SecurityUtils.getCurrentUserId();
            Map<String, Object> order;
            try {
                order = extractData(orderServiceClient.getOrderById(orderId));
            } catch (FeignException ex) {
                // This is an internal service-token call. Its 401/403 is not the browser's
                // authentication failure and must not cause a cookie refresh/logout loop.
                io.micrometer.core.instrument.Metrics.counter("eatzy.review.access_lookup.failures")
                        .increment();
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                        "Order access verification temporarily unavailable");
            }
            boolean participant = false;
            if (order != null)
                for (String field : List.of("customer", "driver"))
                    if (order.get(field) instanceof Map<?, ?> user
                            && actor.toString()
                                    .equals(java.util.Objects.toString(user.get("id"), "")))
                        participant = true;
            if (!participant
                    && role("RESTAURANT")
                    && order != null
                    && order.get("restaurant") instanceof Map<?, ?> target) {
                participant = readsReviewsOf(java.util.Objects.toString(target.get("id"), ""));
            }
            if (!participant) denied();
        }
    }

    public List<ResReviewDTO> getReviewsByTarget(String reviewTarget, String targetName) {
        String target = validTarget(reviewTarget);
        validateTargetName(targetName);
        return legacyResult(
                reviewRepository.findByReviewTargetAndTargetName(target, targetName, legacyLimit()),
                "target/paginated");
    }

    public ResultPaginationDTO getReviewsByCustomerPage(Long customerId, Pageable pageable)
            throws IdInvalidException {
        requireCustomerRead(customerId);
        return pageResult(
                reviewRepository.findPageByCustomerId(customerId, boundedPage(pageable, true)));
    }

    public ResultPaginationDTO getReviewsByOrderPage(Long orderId, Pageable pageable)
            throws IdInvalidException {
        requireOrderRead(orderId);
        return pageResult(reviewRepository.findPageByOrderId(orderId, boundedPage(pageable, true)));
    }

    public ResultPaginationDTO getReviewsByTargetPage(
            String target, String name, Pageable pageable) {
        target = validTarget(target);
        validateTargetName(name);
        return pageResult(
                reviewRepository.findPageByReviewTargetAndTargetName(
                        target, name, boundedPage(pageable, true)));
    }

    private static org.springframework.data.domain.PageRequest legacyLimit() {
        return org.springframework.data.domain.PageRequest.of(0, 101);
    }

    private List<ResReviewDTO> legacyResult(List<Review> rows, String pagePath) {
        if (rows.size() > 100)
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.PAYLOAD_TOO_LARGE,
                    "Use /api/v1/reviews/"
                            + pagePath
                            + "; legacy arrays are limited to 100 reviews");
        return convertBatch(rows);
    }

    private static String validTarget(String target) {
        if (target == null
                || !List.of("restaurant", "driver")
                        .contains(target.toLowerCase(java.util.Locale.ROOT)))
            throw new IllegalArgumentException("Valid review target required");
        return target.toLowerCase(java.util.Locale.ROOT);
    }

    private static void validateTargetName(String name) {
        if (name == null || name.isBlank() || name.length() > 255)
            throw new IllegalArgumentException("Valid review target name required");
    }

    private static void requirePositiveId(Long id) {
        if (id == null || id <= 0) throw new IllegalArgumentException("A positive ID is required");
    }

    private static Pageable boundedPage(Pageable pageable, boolean stableOrder) {
        if (pageable == null || pageable.isUnpaged())
            throw new IllegalArgumentException("Pagination is required");
        var sort =
                stableOrder
                        ? org.springframework.data.domain.Sort.by(
                                org.springframework.data.domain.Sort.Direction.DESC,
                                "createdAt",
                                "id")
                        : pageable.getSort();
        return org.springframework.data.domain.PageRequest.of(
                pageable.getPageNumber(), Math.min(100, pageable.getPageSize()), sort);
    }

    private ResultPaginationDTO pageResult(Page<Review> page) {
        var result = new ResultPaginationDTO();
        var meta = new ResultPaginationDTO.Meta();
        meta.setPage(page.getNumber() + 1);
        meta.setPageSize(page.getSize());
        meta.setTotal(page.getTotalElements());
        meta.setPages(page.getTotalPages());
        result.setMeta(meta);
        result.setResult(convertBatch(page.getContent()));
        return result;
    }

    public ResultPaginationDTO getReviewsByTargetId(String target, Long id, Pageable pageable) {
        target = validTarget(target);
        requirePositiveId(id);
        return pageResult(
                reviewRepository.findByReviewTargetIgnoreCaseAndTargetId(
                        target, id, boundedPage(pageable, true)));
    }

    public ResultPaginationDTO getReviewsByMyRestaurant(
            Specification<Review> spec, Pageable pageable) throws IdInvalidException {
        pageable = boundedPage(pageable, false);
        if (!role("RESTAURANT")) denied();
        var access = restaurantServiceClient.getMyAccess();
        if (access == null || access.restaurantId() == null)
            throw new IdInvalidException("User does not have a restaurant");
        Long restaurantId = access.restaurantId();
        if (!access.may(restaurantId, StoreRight.VIEW_INSIGHTS)) denied();
        Specification<Review> finalSpec =
                (root, query, cb) ->
                        cb.and(
                                cb.equal(root.get("reviewTarget"), "restaurant"),
                                cb.equal(root.get("targetId"), restaurantId));

        if (spec != null) {
            finalSpec = finalSpec.and(spec);
        }

        Page<Review> page = reviewRepository.findAll(finalSpec, pageable);

        ResultPaginationDTO result = new ResultPaginationDTO();
        ResultPaginationDTO.Meta meta = new ResultPaginationDTO.Meta();
        meta.setPage(pageable.getPageNumber() + 1);
        meta.setPageSize(pageable.getPageSize());
        meta.setTotal(page.getTotalElements());
        meta.setPages(page.getTotalPages());
        result.setMeta(meta);
        List<ResReviewDTO> dtoList = convertBatch(page.getContent());
        result.setResult(dtoList);
        return result;
    }

    @Transactional
    public ResReviewDTO createReview(ReqReviewCreateDTO req) throws IdInvalidException {
        if (!role("CUSTOMER")) denied();
        validateText(req.getComment());
        Long customerId = SecurityUtils.getCurrentUserId();

        // 1. Validate Target
        String reviewTarget = req.getReviewTarget().toLowerCase();
        if (!reviewTarget.equals("restaurant") && !reviewTarget.equals("driver")) {
            throw new IdInvalidException("Review target must be either 'restaurant' or 'driver'");
        }

        // 2. Validate Order
        if (req.getOrder() == null || req.getOrder().getId() == null) {
            throw new IdInvalidException("Order id is required");
        }
        Long orderId = req.getOrder().getId();

        Map<String, Object> orderRes;
        try {
            orderRes = extractData(orderServiceClient.getOrderById(orderId));
            if (orderRes == null) {
                throw new IdInvalidException("Order not found with id: " + orderId);
            }
        } catch (FeignException.NotFound e) {
            throw new IdInvalidException("Order not found with id: " + orderId);
        }

        // 3. Verify customer owns order
        Map<String, Object> orderCustomer = (Map<String, Object>) orderRes.get("customer");
        if (orderCustomer == null
                || !customerId.equals(Long.valueOf(orderCustomer.get("id").toString()))) {
            throw new IdInvalidException("You are not allowed to review this order");
        }

        // 4. Check if order is DELIVERED
        if (!"DELIVERED".equals(orderRes.get("orderStatus"))) {
            throw new IdInvalidException("Only delivered orders can be reviewed");
        }

        // 5. Check if already reviewed
        List<Review> existingReviews =
                this.reviewRepository.findByOrderIdAndReviewTarget(orderId, reviewTarget);
        if (!existingReviews.isEmpty()) {
            throw new IdInvalidException(
                    "You have already reviewed this " + reviewTarget + " for this order");
        }

        // Extract Restaurant/Driver Info to set targetName and trigger Score Updates
        Long restaurantId = null;
        List<Long> restaurantTypeIds = new ArrayList<>();
        String targetNameObj = null;

        if (reviewTarget.equals("restaurant")) {
            Map<String, Object> rest = (Map<String, Object>) orderRes.get("restaurant");
            if (rest == null)
                throw new IdInvalidException("Order does not have a restaurant assigned");
            targetNameObj = (String) rest.get("name");
            restaurantId = Long.valueOf(rest.get("id").toString());
            List<Map<String, Object>> types =
                    (List<Map<String, Object>>) rest.get("restaurantTypes");
            if (types != null) {
                for (Map<String, Object> t : types) {
                    restaurantTypeIds.add(Long.valueOf(t.get("id").toString()));
                }
            }
        } else if (reviewTarget.equals("driver")) {
            Map<String, Object> driver = (Map<String, Object>) orderRes.get("driver");
            if (driver == null)
                throw new IdInvalidException("Order does not have a driver assigned");
            targetNameObj = (String) driver.get("name");
        }

        Review review = new Review();
        review.setCustomerId(customerId);
        review.setOrderId(orderId);
        review.setReviewTarget(reviewTarget);
        review.setTargetName(targetNameObj);
        review.setRestaurantId(restaurantId);
        Map<?, ?> targetData =
                (Map<?, ?>)
                        orderRes.get(reviewTarget.equals("restaurant") ? "restaurant" : "driver");
        review.setTargetId(Long.valueOf(targetData.get("id").toString()));
        review.setRating(req.getRating());
        review.setComment(req.getComment());
        review.setCreatedAt(Instant.now());

        Review savedReview = reviewRepository.save(review);
        reviewRepository.flush();

        // 6. Update user score if restaurant
        if (reviewTarget.equals("restaurant")) {
            ScoringEventDTO scoreEvent =
                    new ScoringEventDTO(customerId, restaurantId, restaurantTypeIds);
            kafkaProducerService.publishReviewScoreEvent(scoreEvent, review.getRating());
        }

        // 7. Publish review event to Kafka for Restaurant/Auth services to update
        // global ratings
        kafkaProducerService.publishReviewRatingEvent(savedReview, false);

        return convertToDTO(savedReview);
    }

    @Transactional
    public ResReviewDTO updateReview(Review inputReview) throws IdInvalidException {
        Review currentReview =
                this.reviewRepository
                        .findById(inputReview.getId())
                        .orElseThrow(
                                () ->
                                        new IdInvalidException(
                                                "Review not found with id: "
                                                        + inputReview.getId()));

        boolean author =
                role("CUSTOMER")
                        && java.util.Objects.equals(
                                currentReview.getCustomerId(), SecurityUtils.getCurrentUserId());
        if (!admin()) {
            if (inputReview.getReply() != null && !ownsRestaurant(currentReview)) denied();
            if ((inputReview.getRating() != null || inputReview.getComment() != null) && !author)
                denied();
            if (inputReview.getReply() == null
                    && inputReview.getRating() == null
                    && inputReview.getComment() == null) denied();
        }
        validateText(inputReview.getComment());
        validateText(inputReview.getReply());
        boolean ratingChanged = false;

        if (inputReview.getRating() != null
                && !inputReview.getRating().equals(currentReview.getRating())) {
            if (inputReview.getRating() < 1 || inputReview.getRating() > 5) {
                throw new IdInvalidException("Rating must be between 1 and 5");
            }
            ratingChanged = true;
            currentReview.setRating(inputReview.getRating());
        }
        if (inputReview.getComment() != null) {
            currentReview.setComment(inputReview.getComment());
        }
        if (inputReview.getReply() != null) {
            String source = inputReview.getReplySource() == null ? "MANUAL" : inputReview.getReplySource();
            if (!source.equals("MANUAL") && !source.equals("AI_ASSISTED"))
                throw new IdInvalidException("replySource must be MANUAL or AI_ASSISTED");
            currentReview.setReply(inputReview.getReply());
            currentReview.setRepliedAt(Instant.now());
            currentReview.setReplySource(source);
            if (inputReview.getAiDraftId() != null) currentReview.setAiDraftId(inputReview.getAiDraftId());
        }

        Review updatedReview = reviewRepository.save(currentReview);

        if (ratingChanged) {
            reviewRepository.flush();
            kafkaProducerService.publishReviewRatingEvent(updatedReview, false);
        }

        return convertToDTO(updatedReview);
    }

    @Transactional
    public void deleteReview(Long id) throws IdInvalidException {
        Review review =
                this.reviewRepository
                        .findById(id)
                        .orElseThrow(
                                () -> new IdInvalidException("Review not found with id: " + id));

        if (!admin()
                && !(role("CUSTOMER")
                        && java.util.Objects.equals(
                                review.getCustomerId(), SecurityUtils.getCurrentUserId())))
            denied();
        this.reviewRepository.deleteById(id);
        reviewRepository.flush();
        kafkaProducerService.publishReviewRatingEvent(review, true);
    }

    public ResultPaginationDTO getAllReviews(Specification<Review> spec, Pageable pageable) {
        pageable = boundedPage(pageable, false);
        Page<Review> page = this.reviewRepository.findAll(spec, pageable);
        ResultPaginationDTO result = new ResultPaginationDTO();
        ResultPaginationDTO.Meta meta = new ResultPaginationDTO.Meta();
        meta.setPage(pageable.getPageNumber() + 1);
        meta.setPageSize(pageable.getPageSize());
        meta.setTotal(page.getTotalElements());
        meta.setPages(page.getTotalPages());
        result.setMeta(meta);
        List<ResReviewDTO> dtoList = convertBatch(page.getContent());
        result.setResult(dtoList);
        return result;
    }

    private boolean role(String role) {
        var a =
                org.springframework.security.core.context.SecurityContextHolder.getContext()
                        .getAuthentication();
        return a != null
                && a.getAuthorities().stream()
                        .anyMatch(x -> x.getAuthority().equals("ROLE_" + role));
    }

    /** Reviews are about the stores and come from the customers. */
    private boolean admin() {
        return InteractionAccess.authority("AREA_STORES")
                || InteractionAccess.authority("AREA_CUSTOMERS");
    }

    private boolean readsReviewsOf(String restaurantId) {
        com.eatzy.common.dto.StoreAccess access;
        try {
            access = restaurantServiceClient.getMyAccess();
        } catch (FeignException.BadRequest noStore) {
            return false;
        }
        return access != null
                && access.restaurantId() != null
                && access.restaurantId().toString().equals(restaurantId)
                && access.may(access.restaurantId(), StoreRight.VIEW_INSIGHTS);
    }

    private void denied() {
        throw new org.springframework.security.access.AccessDeniedException("Review access denied");
    }

    private void validateText(String text) {
        if (text != null && text.length() > 4000)
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST,
                    "Review text exceeds 4000 characters");
    }

    private boolean ownsRestaurant(Review review) {
        if (!role("RESTAURANT")
                || !"restaurant".equals(review.getReviewTarget())
                || review.getTargetId() == null) return false;
        return readsReviewsOf(review.getTargetId().toString());
    }
}
