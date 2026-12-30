package com.eatzy.restaurant.ops.service;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.security.StoreRight;
import com.eatzy.restaurant.service.CatalogAccess;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.restaurant.domain.Dish;
import com.eatzy.restaurant.domain.Restaurant;
import com.eatzy.restaurant.ops.domain.*;
import com.eatzy.restaurant.ops.repository.*;
import com.eatzy.restaurant.repository.DishRepository;
import com.eatzy.restaurant.repository.RestaurantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;

/** Nghiệp vụ kho nguyên liệu, giờ mở cửa, ca nhân viên, chi phí món (docs/ai-advisor/14 R1-R4). */
@Service
public class OpsService {
    private final RestaurantRepository restaurants;
    private final DishRepository dishes;
    private final SupplierRepository suppliers;
    private final IngredientRepository ingredients;
    private final DishIngredientRepository bom;
    private final StockTransactionRepository txns;
    private final IngredientStockRepository stocks;
    private final OpeningHoursRepository hours;
    private final RestaurantClosureRepository closures;
    private final StaffShiftRepository shifts;
    private final SoldOutLog soldOut;
    private final CookablePortions portions;

    public OpsService(RestaurantRepository restaurants, DishRepository dishes, SupplierRepository suppliers,
            IngredientRepository ingredients, DishIngredientRepository bom, StockTransactionRepository txns,
            IngredientStockRepository stocks, OpeningHoursRepository hours, RestaurantClosureRepository closures,
            StaffShiftRepository shifts, SoldOutLog soldOut, CookablePortions portions) {
        this.restaurants = restaurants; this.dishes = dishes; this.suppliers = suppliers; this.ingredients = ingredients;
        this.bom = bom; this.txns = txns; this.stocks = stocks; this.hours = hours; this.closures = closures;
        this.shifts = shifts; this.soldOut = soldOut; this.portions = portions;
    }

    /** Quán của người đang đăng nhập (chủ hoặc nhân viên có quyền này); không bao giờ nhận restaurantId từ client. */
    public Restaurant myRestaurant(StoreRight right) throws IdInvalidException {
        Restaurant restaurant = restaurants.findByMember(SecurityUtils.getCurrentUserId())
                .orElseThrow(() -> new IdInvalidException("Your store was not found"));
        CatalogAccess.require(restaurant, right);
        return restaurant;
    }

    private Dish myDish(Long dishId, Long restaurantId) throws IdInvalidException {
        Dish d = dishes.findById(dishId).orElseThrow(() -> new IdInvalidException("This dish does not exist"));
        if (d.getRestaurant() == null || !d.getRestaurant().getId().equals(restaurantId))
            throw new IdInvalidException("This dish is not on your menu");
        return d;
    }

    // ---------- Costs of a dish ----------
    public record DishOps(Long dishId, String name, BigDecimal price, BigDecimal costPrice, String perishability,
            BigDecimal salvageRate, Integer batchSize, Integer maxDailyQty, Integer prepTimeMinutes, String dishType,
            Boolean active, Integer availabilityQuantity, Integer cookableQuantity) {}

    public List<DishOps> listDishOps(Long restaurantId) {
        List<Dish> all = dishes.findByRestaurantId(restaurantId);
        Map<Long, Integer> cookable = portions.of(all.stream().map(Dish::getId).toList());
        return all.stream().map(d -> toOps(d, cookable.get(d.getId()))).toList();
    }

    private DishOps toOps(Dish d, Integer cookable) {
        return new DishOps(d.getId(), d.getName(), d.getPrice(), d.getCostPrice(), d.getPerishability(), d.getSalvageRate(),
                d.getBatchSize(), d.getMaxDailyQty(), d.getPrepTimeMinutes(), d.getDishType(), d.getActive(), d.getAvailabilityQuantity(), cookable);
    }

    @Transactional
    public DishOps updateDishOps(Long restaurantId, Long dishId, DishOps in) throws IdInvalidException {
        Dish d = myDish(dishId, restaurantId);
        if (in.costPrice() != null) d.setCostPrice(in.costPrice());
        if (in.perishability() != null) d.setPerishability(in.perishability());
        if (in.salvageRate() != null) d.setSalvageRate(in.salvageRate());
        if (in.batchSize() != null) d.setBatchSize(in.batchSize());
        if (in.maxDailyQty() != null) d.setMaxDailyQty(in.maxDailyQty());
        if (in.prepTimeMinutes() != null) d.setPrepTimeMinutes(in.prepTimeMinutes());
        if (in.dishType() != null) d.setDishType(in.dishType());
        if (in.active() != null) d.setActive(in.active());
        return toOps(dishes.save(d), portions.of(List.of(dishId)).get(dishId));
    }

    // ---------- Nguyên liệu, định mức, nhà cung cấp ----------
    public List<Supplier> listSuppliers(Long rid) { return suppliers.findByRestaurantId(rid); }
    public Supplier saveSupplier(Long rid, Supplier s) { s.setRestaurantId(rid); return suppliers.save(s); }
    public List<Ingredient> listIngredients(Long rid) { return ingredients.findByRestaurantId(rid); }

    @Transactional
    public Ingredient saveIngredient(Long rid, Ingredient i) throws IdInvalidException {
        if (i.getId() != null) {
            Ingredient old = ingredients.findById(i.getId()).orElseThrow(() -> new IdInvalidException("This ingredient does not exist"));
            if (!old.getRestaurantId().equals(rid)) throw new IdInvalidException("This ingredient is not in your stock");
        }
        i.setRestaurantId(rid);
        if (i.getActive() == null) i.setActive(true);
        Ingredient saved = ingredients.save(i);
        if (!stocks.existsById(saved.getId()))
            stocks.save(IngredientStock.builder().ingredientId(saved.getId()).restaurantId(rid).onHandQty(BigDecimal.ZERO).updatedAt(Instant.now()).build());
        ingredients.flush();
        soldOut.ingredientsChanged(List.of(saved.getId()));
        return saved;
    }

    public List<DishIngredient> listBom(Long rid) {
        List<Long> dishIds = dishes.findByRestaurantId(rid).stream().map(Dish::getId).toList();
        return dishIds.isEmpty() ? List.of() : bom.findByDishIdIn(dishIds);
    }

    @Transactional
    public List<DishIngredient> replaceBom(Long rid, Long dishId, List<DishIngredient> lines) throws IdInvalidException {
        myDish(dishId, rid);
        bom.deleteByDishId(dishId);
        bom.flush(); // xóa xuống DB trước khi chèn lại, tránh trùng khóa (dishId, ingredientId)
        List<DishIngredient> out = new ArrayList<>();
        for (DishIngredient l : lines) {
            Ingredient ing = ingredients.findById(l.getIngredientId()).orElseThrow(() -> new IdInvalidException("This ingredient does not exist"));
            if (!ing.getRestaurantId().equals(rid)) throw new IdInvalidException("This ingredient is not in your stock");
            l.setId(null); l.setDishId(dishId);
            if (l.getWastePct() == null) l.setWastePct(BigDecimal.ZERO);
            out.add(bom.save(l));
        }
        bom.flush();
        soldOut.dishesChanged(List.of(dishId));
        return out;
    }

    // ---------- Giao dịch kho ----------
    @Transactional
    public StockTransaction record(Long rid, StockTransaction t) throws IdInvalidException {
        Ingredient ing = ingredients.findById(t.getIngredientId()).orElseThrow(() -> new IdInvalidException("This ingredient does not exist"));
        if (!ing.getRestaurantId().equals(rid)) throw new IdInvalidException("This ingredient is not in your stock");
        t.setId(null); t.setRestaurantId(rid);
        if (t.getTs() == null) t.setTs(Instant.now());
        if (t.getUnitCost() == null && ing.getUnitCost() != null) t.setUnitCost(ing.getUnitCost());
        StockTransaction saved = txns.save(t);
        applyToStock(saved);
        stocks.flush();
        soldOut.ingredientsChanged(List.of(ing.getId()));
        return saved;
    }

    private void applyToStock(StockTransaction t) {
        IngredientStock s = stocks.findById(t.getIngredientId()).orElseGet(() -> IngredientStock.builder()
                .ingredientId(t.getIngredientId()).restaurantId(t.getRestaurantId()).onHandQty(BigDecimal.ZERO).build());
        BigDecimal q = s.getOnHandQty() == null ? BigDecimal.ZERO : s.getOnHandQty();
        switch (t.getType()) {
            case RECEIPT, ADJUST -> q = q.add(t.getQty());
            case CONSUMPTION, WASTE -> q = q.subtract(t.getQty());
            case STOCKTAKE -> { q = t.getQty(); s.setLastStocktakeAt(t.getTs()); }
        }
        s.setOnHandQty(q);
        s.setUpdatedAt(Instant.now());
        stocks.save(s);
    }

    public List<IngredientStock> currentStock(Long rid) { return stocks.findByRestaurantId(rid); }

    /** Trừ kho theo định mức khi đơn DELIVERED. Idempotent theo orderId. */
    @Transactional
    public int consumeForOrder(Long restaurantId, Long orderId, Map<Long, Integer> dishQty, Instant ts) {
        if (txns.existsBySourceOrderIdAndType(orderId, StockTransaction.Type.CONSUMPTION)) return 0;
        Map<Long, BigDecimal> use = new HashMap<>();
        for (DishIngredient l : bom.findByDishIdIn(dishQty.keySet())) {
            BigDecimal waste = l.getWastePct() == null ? BigDecimal.ZERO : l.getWastePct();
            BigDecimal need = l.getQtyPerPortion().multiply(BigDecimal.valueOf(dishQty.get(l.getDishId())))
                    .multiply(BigDecimal.ONE.add(waste)).setScale(4, RoundingMode.HALF_UP);
            use.merge(l.getIngredientId(), need, BigDecimal::add);
        }
        for (var e : use.entrySet()) {
            StockTransaction t = txns.save(StockTransaction.builder().restaurantId(restaurantId).ingredientId(e.getKey())
                    .type(StockTransaction.Type.CONSUMPTION).qty(e.getValue()).ts(ts).sourceOrderId(orderId).build());
            applyToStock(t);
        }
        stocks.flush();
        soldOut.ingredientsChanged(use.keySet());
        return use.size();
    }

    /** Tồn lý thuyết so với kiểm kê gần nhất: chênh lệch trong kỳ. */
    public record Variance(Long ingredientId, String name, BigDecimal theoretical, BigDecimal actual, BigDecimal diff, BigDecimal diffRate) {}

    public List<Variance> variance(Long rid, Instant from, Instant to) {
        List<StockTransaction> all = txns.findByRestaurantIdAndTsBetweenOrderByTsAsc(rid, from, to);
        Map<Long, List<StockTransaction>> byIng = new LinkedHashMap<>();
        for (StockTransaction t : all) byIng.computeIfAbsent(t.getIngredientId(), k -> new ArrayList<>()).add(t);
        List<Variance> out = new ArrayList<>();
        Map<Long, String> names = new HashMap<>();
        ingredients.findByRestaurantId(rid).forEach(i -> names.put(i.getId(), i.getName()));
        for (var e : byIng.entrySet()) {
            BigDecimal theo = null; BigDecimal consumed = BigDecimal.ZERO; BigDecimal last = null; BigDecimal diffSum = BigDecimal.ZERO;
            for (StockTransaction t : e.getValue()) {
                switch (t.getType()) {
                    case STOCKTAKE -> {
                        if (theo != null) { diffSum = diffSum.add(t.getQty().subtract(theo)); }
                        theo = t.getQty(); last = t.getQty();
                    }
                    case RECEIPT, ADJUST -> { if (theo != null) theo = theo.add(t.getQty()); }
                    case CONSUMPTION, WASTE -> { if (theo != null) theo = theo.subtract(t.getQty()); consumed = consumed.add(t.getQty()); }
                }
            }
            if (last == null) continue;
            BigDecimal rate = consumed.signum() == 0 ? BigDecimal.ZERO : diffSum.negate().divide(consumed, 4, RoundingMode.HALF_UP);
            out.add(new Variance(e.getKey(), names.get(e.getKey()), theo, last, diffSum, rate));
        }
        return out;
    }

    // ---------- Giờ mở cửa ----------
    public List<OpeningHours> listHours(Long rid) { return hours.findByRestaurantIdOrderByDayOfWeekAscSeqAsc(rid); }

    @Transactional
    public List<OpeningHours> replaceHours(Long rid, List<OpeningHours> in) {
        hours.deleteByRestaurantId(rid);
        List<OpeningHours> out = new ArrayList<>();
        int seq = 0;
        for (OpeningHours h : in) { h.setId(null); h.setRestaurantId(rid); if (h.getSeq() == null) h.setSeq(seq++); out.add(hours.save(h)); }
        return out;
    }

    public List<RestaurantClosure> listClosures(Long rid) { return closures.findByRestaurantId(rid); }
    public RestaurantClosure addClosure(Long rid, RestaurantClosure c) { c.setId(null); c.setRestaurantId(rid); return closures.save(c); }

    /** Quán có mở tại thời điểm (giờ địa phương) không: tính cả ca qua đêm và ngày nghỉ. */
    public boolean isOpenAt(Long rid, java.time.LocalDateTime local) {
        final var date = local.toLocalDate();
        if (closures.findByRestaurantId(rid).stream().anyMatch(c -> c.getClosureDate().equals(date))) return false;
        int dow = local.getDayOfWeek().getValue();
        int minutes = local.getHour() * 60 + local.getMinute();
        for (OpeningHours h : hours.findByRestaurantIdOrderByDayOfWeekAscSeqAsc(rid)) {
            int o = toMin(h.getOpenTime()), c = toMin(h.getCloseTime());
            if (c > o) { if (h.getDayOfWeek() == dow && minutes >= o && minutes < c) return true; }
            else { // qua đêm
                if (h.getDayOfWeek() == dow && minutes >= o) return true;
                int prev = dow == 1 ? 7 : dow - 1;
                if (h.getDayOfWeek() == prev && minutes < c) return true;
            }
        }
        return false;
    }

    private static int toMin(String hhmm) { String[] p = hhmm.split(":"); return Integer.parseInt(p[0]) * 60 + Integer.parseInt(p[1]); }

    // ---------- Ca nhân viên ----------
    public void removeClosure(Long rid, Long id) throws IdInvalidException {
        RestaurantClosure c = closures.findById(id).filter(x -> x.getRestaurantId().equals(rid))
                .orElseThrow(() -> new IdInvalidException("This day off does not exist"));
        closures.delete(c);
    }

    public List<StaffShift> listShifts(Long rid) { return shifts.findByRestaurantId(rid); }

    @Transactional
    public List<StaffShift> replaceShifts(Long rid, List<StaffShift> in) {
        shifts.deleteByRestaurantId(rid);
        List<StaffShift> out = new ArrayList<>();
        for (StaffShift s : in) { s.setId(null); s.setRestaurantId(rid); out.add(shifts.save(s)); }
        return out;
    }
}
