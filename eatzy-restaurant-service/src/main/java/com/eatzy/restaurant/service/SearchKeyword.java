package com.eatzy.restaurant.service;

import com.eatzy.restaurant.domain.Restaurant;

import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;

import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.springframework.data.jpa.domain.Specification;

import java.text.Normalizer;
import java.util.Locale;

/**
 * What a customer typed. A letter typed without marks finds every marked form ("pho" finds "Phở"); a
 * letter typed with marks must match exactly, so "phở" does not find "Phố".
 *
 * @param loose LIKE pattern, compared without marks
 * @param exact LIKE pattern, compared with marks; an unmarked vowel, y or d stands for any letter
 */
public record SearchKeyword(String text, String loose, String exact) {
    /** Unlike unicode_ci and general_ci, this one also treats đ as d. DishRepository uses the same name. */
    static final String WITHOUT_MARKS = "utf8mb4_unicode_520_ci";

    /** Null when nothing was typed. */
    public static SearchKeyword of(String typed) {
        if (typed == null || typed.isBlank()) return null;
        String text = Normalizer.normalize(typed.trim(), Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        return new SearchKeyword(text, "%" + text + "%", "%" + text.replaceAll("[aeiouyd]", "_") + "%");
    }

    /** Restaurant name, dish name or menu category name. */
    public Specification<Restaurant> matches() {
        return (root, query, criteria) -> {
            var cb = (HibernateCriteriaBuilder) criteria;
            var dishes = query.subquery(Long.class);
            var dishOwner = dishes.from(Restaurant.class);
            dishes.select(dishOwner.get("id"))
                    .where(
                            cb.equal(dishOwner.get("id"), root.get("id")),
                            like(cb, dishOwner.join("dishCategories").join("dishes").get("name")));
            var categories = query.subquery(Long.class);
            var categoryOwner = categories.from(Restaurant.class);
            categories
                    .select(categoryOwner.get("id"))
                    .where(
                            cb.equal(categoryOwner.get("id"), root.get("id")),
                            like(cb, categoryOwner.join("dishCategories").get("name")));
            return cb.or(like(cb, root.get("name")), cb.exists(dishes), cb.exists(categories));
        };
    }

    private Predicate like(HibernateCriteriaBuilder cb, Expression<String> name) {
        return cb.and(
                cb.like(cb.collate(name, WITHOUT_MARKS), loose),
                cb.like(cb.lower(name), exact));
    }

    boolean isIn(String name) {
        return name != null && plain(name).contains(plain(text));
    }

    private static String plain(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replace('đ', 'd');
    }
}
