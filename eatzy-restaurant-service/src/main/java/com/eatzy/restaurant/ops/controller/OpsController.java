package com.eatzy.restaurant.ops.controller;

import com.eatzy.common.annotation.ApiMessage;
import com.eatzy.common.exception.IdInvalidException;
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

    private Long rid() throws IdInvalidException { return ops.myRestaurant().getId(); }

    @GetMapping("/dish-ops")
    @ApiMessage("Chi phí và vận hành của món")
    public List<DishOps> dishOps() throws IdInvalidException { return ops.listDishOps(rid()); }

    @PutMapping("/dish-ops/{dishId}")
    public DishOps updateDishOps(@PathVariable Long dishId, @RequestBody DishOps body) throws IdInvalidException {
        return ops.updateDishOps(rid(), dishId, body);
    }

    @GetMapping("/inventory/suppliers")
    public List<Supplier> suppliers() throws IdInvalidException { return ops.listSuppliers(rid()); }

    @PostMapping("/inventory/suppliers")
    public Supplier saveSupplier(@RequestBody Supplier s) throws IdInvalidException { return ops.saveSupplier(rid(), s); }

    @GetMapping("/inventory/ingredients")
    public List<Ingredient> ingredients() throws IdInvalidException { return ops.listIngredients(rid()); }

    @PostMapping("/inventory/ingredients")
    public Ingredient saveIngredient(@RequestBody Ingredient i) throws IdInvalidException { return ops.saveIngredient(rid(), i); }

    @GetMapping("/inventory/bom")
    public List<DishIngredient> bom() throws IdInvalidException { return ops.listBom(rid()); }

    @PutMapping("/inventory/bom/{dishId}")
    public List<DishIngredient> replaceBom(@PathVariable Long dishId, @RequestBody List<DishIngredient> lines) throws IdInvalidException {
        return ops.replaceBom(rid(), dishId, lines);
    }

    @GetMapping("/inventory/stock")
    public List<IngredientStock> stock() throws IdInvalidException { return ops.currentStock(rid()); }

    @PostMapping("/inventory/receipts")
    public StockTransaction receipt(@RequestBody StockTransaction t) throws IdInvalidException {
        t.setType(StockTransaction.Type.RECEIPT); return ops.record(rid(), t);
    }

    @PostMapping("/inventory/stocktakes")
    public StockTransaction stocktake(@RequestBody StockTransaction t) throws IdInvalidException {
        t.setType(StockTransaction.Type.STOCKTAKE); return ops.record(rid(), t);
    }

    @PostMapping("/inventory/waste")
    public StockTransaction waste(@RequestBody StockTransaction t) throws IdInvalidException {
        t.setType(StockTransaction.Type.WASTE); return ops.record(rid(), t);
    }

    @GetMapping("/inventory/variance")
    public List<Variance> variance(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) throws IdInvalidException {
        return ops.variance(rid(), from, to);
    }

    @GetMapping("/opening-hours")
    public List<OpeningHours> hours() throws IdInvalidException { return ops.listHours(rid()); }

    @PutMapping("/opening-hours")
    public List<OpeningHours> replaceHours(@RequestBody List<OpeningHours> hours) throws IdInvalidException { return ops.replaceHours(rid(), hours); }

    @GetMapping("/closures")
    public List<RestaurantClosure> closures() throws IdInvalidException { return ops.listClosures(rid()); }

    @PostMapping("/closures")
    public RestaurantClosure addClosure(@RequestBody RestaurantClosure c) throws IdInvalidException { return ops.addClosure(rid(), c); }

    @DeleteMapping("/closures/{id}")
    public void removeClosure(@PathVariable Long id) throws IdInvalidException { ops.removeClosure(rid(), id); }

    @GetMapping("/shifts")
    public List<StaffShift> shifts() throws IdInvalidException { return ops.listShifts(rid()); }

    @PutMapping("/shifts")
    public List<StaffShift> replaceShifts(@RequestBody List<StaffShift> shifts) throws IdInvalidException { return ops.replaceShifts(rid(), shifts); }
}
