package com.eatzy.restaurant.ops.controller;

import com.eatzy.common.annotation.ApiMessage;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.security.StoreRight;
import com.eatzy.restaurant.ops.domain.*;
import com.eatzy.restaurant.ops.service.OpsService;
import com.eatzy.restaurant.ops.service.OpsService.DishOps;
import com.eatzy.restaurant.ops.service.OpsService.Variance;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

/** API cho chủ quán: chi phí món, kho nguyên liệu, giờ mở cửa, ca nhân viên. Luôn lấy quán từ token. */
@RestController
@RequestMapping("/api/v1/restaurants/my")
public class OpsController {
    private final OpsService ops;

    public OpsController(OpsService ops) { this.ops = ops; }

    private Long rid(StoreRight right) throws IdInvalidException { return ops.myRestaurant(right).getId(); }

    @GetMapping("/dish-ops")
    @ApiMessage("Costs of a dish")
    public List<DishOps> dishOps() throws IdInvalidException { return ops.listDishOps(rid(StoreRight.MANAGE_STOCK)); }

    @PutMapping("/dish-ops/{dishId}")
    public DishOps updateDishOps(@PathVariable Long dishId, @RequestBody DishOps body) throws IdInvalidException {
        return ops.updateDishOps(rid(StoreRight.MANAGE_STOCK), dishId, body);
    }

    @GetMapping("/inventory/suppliers")
    public List<Supplier> suppliers() throws IdInvalidException { return ops.listSuppliers(rid(StoreRight.MANAGE_STOCK)); }

    @PostMapping("/inventory/suppliers")
    public Supplier saveSupplier(@RequestBody Supplier s) throws IdInvalidException { return ops.saveSupplier(rid(StoreRight.MANAGE_STOCK), s); }

    @GetMapping("/inventory/ingredients")
    public List<Ingredient> ingredients() throws IdInvalidException { return ops.listIngredients(rid(StoreRight.MANAGE_STOCK)); }

    @PostMapping("/inventory/ingredients")
    public Ingredient saveIngredient(@RequestBody Ingredient i) throws IdInvalidException { return ops.saveIngredient(rid(StoreRight.MANAGE_STOCK), i); }

    @GetMapping("/inventory/bom")
    public List<DishIngredient> bom() throws IdInvalidException { return ops.listBom(rid(StoreRight.MANAGE_STOCK)); }

    @PutMapping("/inventory/bom/{dishId}")
    public List<DishIngredient> replaceBom(@PathVariable Long dishId, @RequestBody List<DishIngredient> lines) throws IdInvalidException {
        return ops.replaceBom(rid(StoreRight.MANAGE_STOCK), dishId, lines);
    }

    @GetMapping("/inventory/stock")
    public List<IngredientStock> stock() throws IdInvalidException { return ops.currentStock(rid(StoreRight.MANAGE_STOCK)); }

    @PostMapping("/inventory/receipts")
    public StockTransaction receipt(@RequestBody StockTransaction t) throws IdInvalidException {
        t.setType(StockTransaction.Type.RECEIPT); return ops.record(rid(StoreRight.MANAGE_STOCK), t);
    }

    @PostMapping("/inventory/stocktakes")
    public StockTransaction stocktake(@RequestBody StockTransaction t) throws IdInvalidException {
        t.setType(StockTransaction.Type.STOCKTAKE); return ops.record(rid(StoreRight.MANAGE_STOCK), t);
    }

    @PostMapping("/inventory/waste")
    public StockTransaction waste(@RequestBody StockTransaction t) throws IdInvalidException {
        t.setType(StockTransaction.Type.WASTE); return ops.record(rid(StoreRight.MANAGE_STOCK), t);
    }

    @GetMapping("/inventory/variance")
    public List<Variance> variance(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) throws IdInvalidException {
        return ops.variance(rid(StoreRight.MANAGE_STOCK), from, to);
    }

    @GetMapping("/opening-hours")
    public List<OpeningHours> hours() throws IdInvalidException { return ops.listHours(rid(StoreRight.MANAGE_SHIFTS)); }

    @PutMapping("/opening-hours")
    public List<OpeningHours> replaceHours(@RequestBody List<OpeningHours> hours) throws IdInvalidException { return ops.replaceHours(rid(StoreRight.MANAGE_SHIFTS), hours); }

    @GetMapping("/closures")
    public List<RestaurantClosure> closures() throws IdInvalidException { return ops.listClosures(rid(StoreRight.MANAGE_SHIFTS)); }

    @PostMapping("/closures")
    public RestaurantClosure addClosure(@RequestBody RestaurantClosure c) throws IdInvalidException { return ops.addClosure(rid(StoreRight.MANAGE_SHIFTS), c); }

    @DeleteMapping("/closures/{id}")
    public void removeClosure(@PathVariable Long id) throws IdInvalidException { ops.removeClosure(rid(StoreRight.MANAGE_SHIFTS), id); }

    @GetMapping("/shifts")
    public List<StaffShift> shifts() throws IdInvalidException { return ops.listShifts(rid(StoreRight.MANAGE_SHIFTS)); }

    @PutMapping("/shifts")
    public List<StaffShift> replaceShifts(@RequestBody List<StaffShift> shifts) throws IdInvalidException { return ops.replaceShifts(rid(StoreRight.MANAGE_SHIFTS), shifts); }
}
