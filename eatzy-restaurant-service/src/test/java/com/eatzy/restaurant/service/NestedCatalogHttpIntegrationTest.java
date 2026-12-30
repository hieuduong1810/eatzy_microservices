package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.eatzy.common.config.FormatRestResponse;
import com.eatzy.common.exception.GlobalException;
import com.eatzy.restaurant.controller.*;
import com.eatzy.restaurant.domain.*;
import com.eatzy.restaurant.mapper.*;
import com.eatzy.restaurant.repository.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;

import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.*;
import org.springframework.context.annotation.*;
import org.springframework.core.MethodParameter;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.orm.jpa.support.OpenEntityManagerInViewInterceptor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.*;
import org.springframework.web.servlet.handler.WebRequestHandlerInterceptorAdapter;

import java.math.BigDecimal;
import java.util.*;

/**
 * Actual controllers/service proxies/JPA/JSON with request-scoped OSIV, no outer test transaction.
 * Security filter/JWT verification is separate; these cases exercise business ownership guards.
 */
@SpringJUnitConfig({
    StockReservationIntegrationTest.Config.class,
    CatalogWriteAtomicityIntegrationTest.Config.class,
    NestedCatalogHttpIntegrationTest.Config.class
})
class NestedCatalogHttpIntegrationTest {
    @Autowired DishService service;
    @Autowired com.eatzy.restaurant.ops.service.CookablePortions portions;
    @Autowired RestaurantService restaurantLookup;
    @Autowired DishCategoryService categoryService;
    @Autowired MenuOptionGroupService groupService;
    @Autowired MenuOptionService optionService;
    @Autowired RestaurantTypeService typeService;
    @Autowired DishRepository dishes;
    @Autowired DishCategoryRepository categories;
    @Autowired RestaurantRepository restaurants;
    @Autowired RestaurantTypeRepository types;

    @Autowired
    @Qualifier("menuOptionGroupRepository")
    MenuOptionGroupRepository groups;

    @Autowired
    @Qualifier("menuOptionRepository")
    MenuOptionRepository options;

    @Autowired
    @Qualifier("gatedGroups")
    MenuOptionGroupRepository gatedGroups;

    @Autowired
    @Qualifier("gatedOptions")
    MenuOptionRepository gatedOptions;

    @Autowired EntityManagerFactory emf;
    final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    MockMvc mvc;
    Restaurant ownRestaurant, foreignRestaurant;
    Dish own, sibling, foreign;
    DishCategory category, foreignCategory;
    MenuOptionGroup ownGroup, sameDishGroup, siblingGroup, foreignGroup;
    MenuOption ownOption, sameDishOption, siblingOption, foreignOption;

    @Configuration
    @Import({MenuOptionGroupService.class, MenuOptionService.class, RestaurantTypeService.class})
    static class Config {}

    @BeforeEach
    void setup() {
        reset(gatedGroups, gatedOptions, restaurantLookup);
        clearData();
        var type =
                types.saveAndFlush(RestaurantType.builder().name("Type").slug("http-type").build());
        ownRestaurant =
                restaurants.saveAndFlush(
                        Restaurant.builder()
                                .slug("http-own")
                                .name("Own")
                                .ownerId(1L)
                                .restaurantTypes(new ArrayList<>(List.of(type)))
                                .build());
        foreignRestaurant =
                restaurants.saveAndFlush(
                        Restaurant.builder()
                                .slug("http-other")
                                .name("Other")
                                .ownerId(2L)
                                .restaurantTypes(new ArrayList<>(List.of(type)))
                                .build());
        category =
                categories.saveAndFlush(
                        DishCategory.builder()
                                .name("Own category")
                                .slug("http-category")
                                .restaurant(ownRestaurant)
                                .build());
        foreignCategory =
                categories.saveAndFlush(
                        DishCategory.builder()
                                .name("Other category")
                                .slug("http-other-category")
                                .restaurant(foreignRestaurant)
                                .build());
        own = dish("Own dish", ownRestaurant, category);
        sibling = dish("Sibling dish", ownRestaurant, category);
        foreign = dish("Other dish", foreignRestaurant, foreignCategory);
        ownGroup = group(own, "Size");
        sameDishGroup = group(own, "Extras");
        siblingGroup = group(sibling, "Sibling");
        foreignGroup = group(foreign, "Foreign");
        ownOption = option(ownGroup, "Regular");
        sameDishOption = option(sameDishGroup, "Extra");
        siblingOption = option(siblingGroup, "Sibling");
        foreignOption = option(foreignGroup, "Foreign");
        when(restaurantLookup.getRestaurantOf(anyLong()))
                .thenAnswer(c -> restaurants.findByOwnerId(c.getArgument(0)).orElse(null));
        when(restaurantLookup.getRestaurantById(anyLong()))
                .thenAnswer(c -> restaurants.findById(c.getArgument(0)).orElse(null));
        as(1, "RESTAURANT");
        var view = new OpenEntityManagerInViewInterceptor();
        view.setEntityManagerFactory(emf);
        var paging = new PageableHandlerMethodArgumentResolver();
        paging.setOneIndexedParameters(true);
        paging.setMaxPageSize(100);
        HandlerMethodArgumentResolver noFilter =
                new HandlerMethodArgumentResolver() {
                    public boolean supportsParameter(MethodParameter p) {
                        return Specification.class.isAssignableFrom(p.getParameterType());
                    }

                    public Object resolveArgument(
                            MethodParameter p,
                            ModelAndViewContainer m,
                            NativeWebRequest w,
                            org.springframework.web.bind.support.WebDataBinderFactory b) {
                        return null;
                    }
                };
        mvc =
                MockMvcBuilders.standaloneSetup(
                                new DishController(service, new DishMapper(), portions),
                                new DishCategoryController(categoryService),
                                new MenuOptionGroupController(groupService),
                                new MenuOptionController(optionService),
                                new RestaurantTypeController(typeService))
                        .addInterceptors(new WebRequestHandlerInterceptorAdapter(view))
                        .setCustomArgumentResolvers(paging, noFilter)
                        .setMessageConverters(
                                new org.springframework.http.converter.json
                                        .MappingJackson2HttpMessageConverter(json))
                        .setControllerAdvice(new GlobalException(), new FormatRestResponse())
                        .build();
    }

    @AfterEach
    void clean() {
        reset(gatedGroups, gatedOptions, restaurantLookup);
        clearData();
        SecurityContextHolder.clearContext();
    }

    void clearData() {
        options.deleteAll();
        groups.deleteAll();
        dishes.deleteAll();
        categories.deleteAll();
        restaurants.deleteAll();
        types.deleteAll();
    }

    Dish dish(String name, Restaurant r, DishCategory c) {
        return dishes.saveAndFlush(
                Dish.builder()
                        .restaurant(r)
                        .category(c)
                        .name(name)
                        .price(BigDecimal.TEN)
                        .availabilityQuantity(7)
                        .build());
    }

    MenuOptionGroup group(Dish d, String name) {
        return groups.saveAndFlush(
                MenuOptionGroup.builder()
                        .dish(d)
                        .groupName(name)
                        .minChoices(0)
                        .maxChoices(1)
                        .build());
    }

    MenuOption option(MenuOptionGroup g, String name) {
        return options.saveAndFlush(
                MenuOption.builder()
                        .menuOptionGroup(g)
                        .name(name)
                        .priceAdjustment(BigDecimal.ONE)
                        .isAvailable(true)
                        .build());
    }

    void as(long id, String role) {
        var jwt =
                Jwt.withTokenValue("synthetic")
                        .header("alg", "none")
                        .subject("fixture")
                        .claim("user", Map.of("id", id))
                        .build();
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new JwtAuthenticationToken(
                                jwt, authorities(role)));
    }

    ObjectNode groupBody(long id) {
        return json.createObjectNode()
                .put("id", id)
                .put("groupName", "Tampered")
                .put("minChoices", 0)
                .put("maxChoices", 1);
    }

    ObjectNode optionBody(long id) {
        return json.createObjectNode()
                .put("id", id)
                .put("name", "Tampered")
                .put("priceAdjustment", 2)
                .put("isAvailable", false);
    }

    ObjectNode body() {
        return json.createObjectNode()
                .put("id", own.getId())
                .put("name", "Tampered")
                .put("price", 20)
                .put("availabilityQuantity", 0);
    }

    @Test
    void administratorWithoutRestaurantCanEditExistingDishButCannotMoveItsCategoryAcrossRestaurants() throws Exception {
        as(99L, "ADMIN");
        mvc.perform(put("/api/v1/dishes").contentType(MediaType.APPLICATION_JSON).content(body().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.name").value("Tampered"));
        var before = snapshot();
        var move = body();
        move.putObject("category").put("id", foreignCategory.getId());
        mvc.perform(put("/api/v1/dishes").contentType(MediaType.APPLICATION_JSON).content(move.toString()))
                .andExpect(status().isBadRequest());
        assertThat(snapshot()).isEqualTo(before);
        assertThat(dishes.findById(own.getId()).orElseThrow().getRestaurant().getId()).isEqualTo(ownRestaurant.getId());
    }

    List<String> snapshot() {
        var s = new ArrayList<String>();
        dishes.findAll().stream()
                .sorted(Comparator.comparing(Dish::getId))
                .forEach(
                        d ->
                                s.add(
                                        "d:"
                                                + d.getId()
                                                + ":"
                                                + d.getName()
                                                + ":"
                                                + d.getPrice()
                                                + ":"
                                                + d.getAvailabilityQuantity()
                                                + ":"
                                                + d.getVersion()
                                                + ":"
                                                + d.getCategory().getId()));
        groups.findAll().stream()
                .sorted(Comparator.comparing(MenuOptionGroup::getId))
                .forEach(
                        g ->
                                s.add(
                                        "g:"
                                                + g.getId()
                                                + ":"
                                                + g.getGroupName()
                                                + ":"
                                                + g.getMinChoices()
                                                + ":"
                                                + g.getMaxChoices()
                                                + ":"
                                                + g.getDish().getId()));
        options.findAll().stream()
                .sorted(Comparator.comparing(MenuOption::getId))
                .forEach(
                        o ->
                                s.add(
                                        "o:"
                                                + o.getId()
                                                + ":"
                                                + o.getName()
                                                + ":"
                                                + o.getPriceAdjustment()
                                                + ":"
                                                + o.getIsAvailable()
                                                + ":"
                                                + o.getMenuOptionGroup().getId()));
        return s;
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "foreign_group",
                "sibling_group",
                "unknown_group",
                "duplicate_group",
                "same_dish_foreign_option",
                "sibling_option",
                "foreign_option",
                "unknown_option",
                "duplicate_option",
                "null_group",
                "null_option",
                "new_group_missing_name",
                "new_option_missing_name",
                "new_option_missing_price",
                "negative_dish_price",
                "blank_dish_name",
                "blank_existing_group_name",
                "blank_existing_option_name",
                "negative_option_price",
                "negative_stock",
                "negative_min",
                "too_large_max",
                "inverted_range",
                "too_many_groups",
                "too_many_options",
                "foreign_category"
            })
    void hostileNestedInputCannotChangeAnyStoredTree(String attack) throws Exception {
        var before = snapshot();
        var body = body();
        var list = body.putArray("menuOptionGroups");
        var g = groupBody(ownGroup.getId());
        list.add(g);
        switch (attack) {
            case "foreign_group" -> g.put("id", foreignGroup.getId());
            case "sibling_group" -> g.put("id", siblingGroup.getId());
            case "unknown_group" -> g.put("id", Long.MAX_VALUE);
            case "duplicate_group" -> list.add(g.deepCopy());
            case "same_dish_foreign_option" -> g.putArray("menuOptions")
                    .add(optionBody(sameDishOption.getId()));
            case "sibling_option" -> g.putArray("menuOptions")
                    .add(optionBody(siblingOption.getId()));
            case "foreign_option" -> g.putArray("menuOptions")
                    .add(optionBody(foreignOption.getId()));
            case "unknown_option" -> g.putArray("menuOptions").add(optionBody(Long.MAX_VALUE));
            case "duplicate_option" -> {
                var opts = g.putArray("menuOptions");
                opts.add(optionBody(ownOption.getId()));
                opts.add(optionBody(ownOption.getId()));
            }
            case "null_group" -> {
                list.removeAll();
                list.addNull();
            }
            case "null_option" -> g.putArray("menuOptions").addNull();
            case "new_group_missing_name" -> {
                g.remove("id");
                g.put("groupName", " ");
            }
            case "new_option_missing_name" -> g.putArray("menuOptions")
                    .add(json.createObjectNode().put("priceAdjustment", 1));
            case "new_option_missing_price" -> g.putArray("menuOptions")
                    .add(json.createObjectNode().put("name", "New"));
            case "negative_dish_price" -> body.put("price", -1);
            case "blank_dish_name" -> body.put("name", " ");
            case "blank_existing_group_name" -> g.put("groupName", " ");
            case "blank_existing_option_name" -> g.putArray("menuOptions")
                    .add(optionBody(ownOption.getId()).put("name", " "));
            case "negative_option_price" -> g.putArray("menuOptions")
                    .add(optionBody(ownOption.getId()).put("priceAdjustment", -1));
            case "negative_stock" -> body.put("availabilityQuantity", -1);
            case "negative_min" -> g.put("minChoices", -1);
            case "too_large_max" -> g.put("maxChoices", 31);
            case "inverted_range" -> g.put("minChoices", 2);
            case "too_many_groups" -> {
                list.removeAll();
                for (int i = 0; i < 31; i++)
                    list.add(json.createObjectNode().put("groupName", "G" + i));
            }
            case "too_many_options" -> {
                var opts = g.putArray("menuOptions");
                for (int i = 0; i < 31; i++)
                    opts.add(
                            json.createObjectNode().put("name", "O" + i).put("priceAdjustment", 1));
            }
            case "foreign_category" -> body.putObject("category")
                    .put("id", foreignCategory.getId());
            default -> throw new AssertionError(attack);
        }
        mvc.perform(
                        put("/api/v1/dishes")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsBytes(body)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.statusCode").value(400));
        assertThat(snapshot()).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.001", "100000000", "1e20", "1e2147483647", "1e-2147483647"})
    void excessMoneyPrecisionIsRejectedBeforeDatabaseRounding(String amount) throws Exception {
        var before = snapshot();
        var money = new BigDecimal(amount);
        var dish = json.createObjectNode().put("id", own.getId()).put("price", money);
        mvc.perform(
                        put("/api/v1/dishes")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsBytes(dish)))
                .andExpect(status().isBadRequest());
        var option =
                json.createObjectNode().put("id", ownOption.getId()).put("priceAdjustment", money);
        mvc.perform(
                        put("/api/v1/menu-options")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsBytes(option)))
                .andExpect(status().isBadRequest());
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void exactBoundaryZeroAndTrailingZerosAreStoredWithoutValueLoss() throws Exception {
        for (String value :
                List.of("0", "1.2300", "99999999.99", "0e-2147483647", "0e2147483647")) {
            var money = new BigDecimal(value);
            var dish = json.createObjectNode().put("id", own.getId()).put("price", money);
            mvc.perform(
                            put("/api/v1/dishes")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(json.writeValueAsBytes(dish)))
                    .andExpect(status().isOk());
            assertThat(dishes.findById(own.getId()).orElseThrow().getPrice())
                    .isEqualByComparingTo(money);
            var option =
                    json.createObjectNode()
                            .put("id", ownOption.getId())
                            .put("priceAdjustment", money);
            mvc.perform(
                            put("/api/v1/menu-options")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(json.writeValueAsBytes(option)))
                    .andExpect(status().isOk());
            assertThat(options.findById(ownOption.getId()).orElseThrow().getPriceAdjustment())
                    .isEqualByComparingTo(money);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"dish", "group", "option"})
    void blankAndOverlongNamesAreRejectedWithoutMutation(String kind) throws Exception {
        var before = snapshot();
        for (String name : List.of("   ", "x".repeat(256))) {
            long id =
                    kind.equals("dish")
                            ? own.getId()
                            : kind.equals("group") ? ownGroup.getId() : ownOption.getId();
            String path =
                    kind.equals("dish")
                            ? "dishes"
                            : kind.equals("group") ? "menu-option-groups" : "menu-options";
            var body =
                    json.createObjectNode()
                            .put("id", id)
                            .put(kind.equals("group") ? "groupName" : "name", name);
            mvc.perform(
                            put("/api/v1/" + path)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(json.writeValueAsBytes(body)))
                    .andExpect(status().isBadRequest());
            assertThat(snapshot()).isEqualTo(before);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"category", "option"})
    void writeOnlyParentCannotForgeOwnershipOrLeakIntoResponse(String kind) throws Exception {
        String path = kind.equals("category") ? "dish-categories" : "menu-options";
        String parent = kind.equals("category") ? "restaurant" : "menuOptionGroup";
        long foreignId = kind.equals("category") ? foreignRestaurant.getId() : foreignGroup.getId();
        long ownId = kind.equals("category") ? ownRestaurant.getId() : ownGroup.getId();
        var body = json.createObjectNode().put("name", "New parent-binding fixture");
        if (kind.equals("category")) body.put("slug", "parent-binding");
        else body.put("priceAdjustment", 0);
        var supplied = body.putObject(parent).put("id", foreignId);
        if (kind.equals("category")) supplied.put("ownerId", 1);
        else supplied.putObject("dish").putObject("restaurant").put("ownerId", 1);
        var before = snapshot();
        mvc.perform(
                        post("/api/v1/" + path)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsBytes(body)))
                .andExpect(status().isForbidden());
        assertThat(snapshot()).isEqualTo(before);
        supplied.put("id", ownId);
        if (kind.equals("category")) supplied.put("ownerId", 2);
        else ((ObjectNode) supplied.path("dish").path("restaurant")).put("ownerId", 2);
        var created =
                mvc.perform(
                                post("/api/v1/" + path)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(json.writeValueAsBytes(body)))
                        .andExpect(status().is(kind.equals("category") ? 201 : 200))
                        .andExpect(jsonPath("$.data." + parent).doesNotExist());
        if (kind.equals("option")) created.andExpect(jsonPath("$.data.isAvailable").value(true));
        assertThat(restaurants.findById(ownRestaurant.getId()).orElseThrow().getOwnerId())
                .isEqualTo(1L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CUSTOMER", "DRIVER", "RESTAURANT_OTHER"})
    void wrongActorCannotUseAnOtherwiseValidNestedUpdate(String actor) throws Exception {
        var before = snapshot();
        as(
                actor.equals("RESTAURANT_OTHER") ? 2 : 1,
                actor.equals("RESTAURANT_OTHER") ? "RESTAURANT" : actor);
        mvc.perform(
                        put("/api/v1/dishes")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsBytes(body())))
                .andExpect(status().is4xxClientError());
        assertThat(snapshot()).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(strings = {"group", "option"})
    void createCannotReuseAnExistingNestedIdentity(String kind) throws Exception {
        var before = snapshot();
        var body = body();
        body.remove("id");
        body.put("name", "New dish");
        var g = groupBody(ownGroup.getId());
        if (kind.equals("option")) {
            g.remove("id");
            g.putArray("menuOptions").add(optionBody(ownOption.getId()));
        }
        body.putArray("menuOptionGroups").add(g);
        mvc.perform(
                        post("/api/v1/dishes")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsBytes(body)))
                .andExpect(status().isBadRequest());
        assertThat(snapshot()).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "dishes",
                "dish",
                "dish_restaurant",
                "dish_category",
                "groups",
                "group",
                "dish_groups",
                "options",
                "option",
                "group_options",
                "categories",
                "category",
                "restaurant_categories",
                "types"
            })
    void allCatalogReadShapesSerializeWithoutCyclesOrHibernateInternals(String route)
            throws Exception {
        String path =
                switch (route) {
                    case "dishes" -> "/dishes";
                    case "dish" -> "/dishes/" + own.getId();
                    case "dish_restaurant" -> "/dishes/restaurant/" + ownRestaurant.getId();
                    case "dish_category" -> "/dishes/category/" + category.getId();
                    case "groups" -> "/menu-option-groups";
                    case "group" -> "/menu-option-groups/" + ownGroup.getId();
                    case "dish_groups" -> "/menu-option-groups/dish/" + own.getId();
                    case "options" -> "/menu-options";
                    case "option" -> "/menu-options/" + ownOption.getId();
                    case "group_options" -> "/menu-options/group/" + ownGroup.getId();
                    case "categories" -> "/dish-categories";
                    case "category" -> "/dish-categories/" + category.getId();
                    case "restaurant_categories" -> "/dish-categories/restaurant/"
                            + ownRestaurant.getId();
                    case "types" -> "/restaurant-types";
                    default -> throw new AssertionError(route);
                };
        var response =
                mvc.perform(get("/api/v1" + path).param("page", "1").param("size", "5"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(response)
                .hasSizeLessThan(100000)
                .doesNotContain("hibernateLazyInitializer", "ByteBuddy", "\"handler\"");
        var tree = json.readTree(response);
        assertThat(tree.path("statusCode").asInt()).isEqualTo(200);
        assertThat(tree.hasNonNull("data")).isTrue();
        assertThat(depth(tree)).isLessThanOrEqualTo(14);
    }

    int depth(JsonNode node) {
        int max = 0;
        for (var child : node) max = Math.max(max, depth(child));
        return 1 + max;
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "POST_GROUP",
                "PUT_GROUP",
                "POST_OPTION",
                "PUT_OPTION",
                "POST_CATEGORY",
                "PUT_CATEGORY",
                "POST_TYPE",
                "PUT_TYPE"
            })
    void allEntityReturningCatalogWritesSerializeAfterPersistence(String route) throws Exception {
        boolean create = route.startsWith("POST");
        String path;
        ObjectNode body = json.createObjectNode();
        if (route.endsWith("GROUP")) {
            path = "/menu-option-groups";
            body.put("groupName", "New group").put("minChoices", 0).put("maxChoices", 1);
            if (!create) body.put("id", ownGroup.getId());
            body.putObject("dish").put("id", own.getId());
        } else if (route.endsWith("OPTION")) {
            path = "/menu-options";
            body.put("name", "New option").put("priceAdjustment", 0).put("isAvailable", false);
            if (!create) body.put("id", ownOption.getId());
            body.putObject("menuOptionGroup").put("id", ownGroup.getId());
        } else if (route.endsWith("CATEGORY")) {
            path = "/dish-categories";
            body.put("name", "New category")
                    .put("slug", "new-http-category")
                    .put("displayOrder", 0);
            if (!create) body.put("id", category.getId());
            body.putObject("restaurant").put("id", ownRestaurant.getId());
        } else {
            as(1, "ADMIN");
            path = "/restaurant-types";
            body.put("name", "New type").put("slug", "new-http-type").put("displayOrder", 0);
            if (!create) body.put("id", types.findAll().get(0).getId());
        }
        var request = create ? post("/api/v1" + path) : put("/api/v1" + path);
        var response =
                mvc.perform(
                                request.contentType(MediaType.APPLICATION_JSON)
                                        .content(json.writeValueAsBytes(body)))
                        .andExpect(status().is2xxSuccessful())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        var tree = json.readTree(response);
        assertThat(tree.path("data").path("id").asLong()).isPositive();
        assertThat(depth(tree)).isLessThanOrEqualTo(14);
        assertThat(response).doesNotContain("hibernateLazyInitializer", "ByteBuddy");
    }

    /** A main administrator has every area. */
    private static List<SimpleGrantedAuthority> authorities(String role) {
        var names = new java.util.ArrayList<>(List.of("ROLE_" + role));
        if (role.equals("ADMIN"))
            for (var area : com.eatzy.common.security.AdminArea.values()) names.add(area.authority());
        return names.stream().map(SimpleGrantedAuthority::new).toList();
    }
}
