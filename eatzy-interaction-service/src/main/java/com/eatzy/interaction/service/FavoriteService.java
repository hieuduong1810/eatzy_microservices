package com.eatzy.interaction.service;

import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.interaction.designpattern.adapter.AuthServiceClient;
import com.eatzy.interaction.designpattern.adapter.RestaurantServiceClient;
import com.eatzy.interaction.domain.Favorite;
import com.eatzy.interaction.dto.response.ResFavouriteDTO;
import com.eatzy.interaction.repository.FavoriteRepository;
import feign.FeignException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class FavoriteService {
    private final FavoriteRepository favoriteRepository;
    private final AuthServiceClient authServiceClient;
    private final RestaurantServiceClient restaurantServiceClient;

    public FavoriteService(FavoriteRepository favoriteRepository,
            AuthServiceClient authServiceClient,
            RestaurantServiceClient restaurantServiceClient) {
        this.favoriteRepository = favoriteRepository;
        this.authServiceClient = authServiceClient;
        this.restaurantServiceClient = restaurantServiceClient;
    }

    public ResFavouriteDTO convertToDTO(Favorite favorite) {
        if (favorite == null) {
            return null;
        }
        ResFavouriteDTO dto = new ResFavouriteDTO();
        dto.setId(favorite.getId());


        // 1. Fetch User Info from Auth Service
        try {
            Map<String, Object> userMap = authServiceClient.getUserById(favorite.getCustomerId());

            if (userMap != null) {
                ResFavouriteDTO.User customerDTO = new ResFavouriteDTO.User();
                customerDTO.setId(favorite.getCustomerId());
                customerDTO.setName((String) userMap.get("name"));
                dto.setCustomer(customerDTO);
            }
        } catch (FeignException e) {
        }

        // 2. Fetch Restaurant Info from Restaurant Service
        try {
            Map<String, Object> restMap = restaurantServiceClient.getRestaurantById(favorite.getRestaurantId());

            if (restMap != null) {
                ResFavouriteDTO.Restaurant restaurantDTO = new ResFavouriteDTO.Restaurant();
                restaurantDTO.setId(favorite.getRestaurantId());
                restaurantDTO.setName((String) restMap.get("name"));
                restaurantDTO.setSlug((String) restMap.get("slug"));
                restaurantDTO.setAddress((String) restMap.get("address"));
                restaurantDTO.setDescription((String) restMap.get("description"));
                restaurantDTO.setStatus((String) restMap.get("status"));
                restaurantDTO.setImageUrl((String) restMap.get("avatarUrl"));

                if (restMap.get("averageRating") != null) {
                    restaurantDTO.setAverageRating(new BigDecimal(restMap.get("averageRating").toString()));
                }

                // Map restaurantTypes
                if (restMap.get("restaurantTypes") != null) {
                    List<Map<String, Object>> typesList = (List<Map<String, Object>>) restMap.get("restaurantTypes");

                    restaurantDTO.setRestaurantTypes(typesList.stream().map(type -> {
                        ResFavouriteDTO.RestaurantType typeDTO = new ResFavouriteDTO.RestaurantType();
                        typeDTO.setId(Long.valueOf(type.get("id").toString()));
                        typeDTO.setName((String) type.get("name"));
                        return typeDTO;
                    }).collect(Collectors.toList()));
                }
                dto.setRestaurant(restaurantDTO);
            }
        } catch (FeignException e) {
        }

        return dto;
    }

    public ResFavouriteDTO getFavouriteById(Long id) {
        Optional<Favorite> favouriteOpt = this.favoriteRepository.findById(id);
        favouriteOpt.ifPresent(f -> InteractionAccess.owner(f.getCustomerId()));
        return convertToDTO(favouriteOpt.orElse(null));
    }

    public List<ResFavouriteDTO> getFavouritesByCustomerId(Long customerId) {
        InteractionAccess.owner(customerId);
        var rows=this.favoriteRepository.findByCustomerId(customerId,org.springframework.data.domain.PageRequest.of(0,101));
        if(rows.size()>100) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.PAYLOAD_TOO_LARGE,"Use the paginated favorites endpoint");
        return convertBatch(rows);
    }

    public ResFavouriteDTO createFavourite(Long restaurantId) throws IdInvalidException {
        Long customerId = SecurityUtils.getCurrentUserId();

        // Check if restaurant exists
        try {
            // The Feign client handles the 404 case by throwing FeignException.NotFound.
            // We just need to call it. If it completes without an exception, the restaurant
            // exists.
            restaurantServiceClient.getRestaurantById(restaurantId);
        } catch (FeignException.NotFound e) {
            // If the client throws NotFound, it means the restaurant doesn't exist.
            throw new IdInvalidException("Restaurant not found with id: " + restaurantId);
        }

        // Check if already favorited
        boolean exists = this.favoriteRepository.existsByCustomerIdAndRestaurantId(customerId, restaurantId);
        if (exists) {
            throw new IdInvalidException("This restaurant is already in favorites");
        }

        Favorite favourite = new Favorite();
        favourite.setCustomerId(customerId);
        favourite.setRestaurantId(restaurantId);

        Favorite savedFavorite = favoriteRepository.save(favourite);
        return convertToDTO(savedFavorite);
    }

    public void deleteFavourite(Long id) throws IdInvalidException {
        Long customerId = SecurityUtils.getCurrentUserId();
        Favorite favorite = favoriteRepository.findById(id)
                .orElseThrow(() -> new IdInvalidException("Favorite not found with id: " + id));

        if (!favorite.getCustomerId().equals(customerId)) {
            throw new IdInvalidException("You do not have permission to delete this favorite");
        }
        this.favoriteRepository.deleteById(id);
    }

    public ResultPaginationDTO getAllFavourites(Specification<Favorite> spec, Pageable pageable) {
        if (pageable.getPageSize() > 100) throw new IllegalArgumentException("Page size exceeds 100");
        if (!InteractionAccess.authority("AREA_CUSTOMERS")) {
            Long actorId = InteractionAccess.actor();
            Specification<Favorite> owner = (r, q, cb) -> cb.equal(r.get("customerId"), actorId);
            spec = spec == null ? owner : owner.and(spec);
        }
        Page<Favorite> page = this.favoriteRepository.findAll(spec, pageable);
        ResultPaginationDTO result = new ResultPaginationDTO();
        ResultPaginationDTO.Meta meta = new ResultPaginationDTO.Meta();
        meta.setPage(pageable.getPageNumber() + 1);
        meta.setPageSize(pageable.getPageSize());
        meta.setTotal(page.getTotalElements());
        meta.setPages(page.getTotalPages());
        result.setMeta(meta);
        List<ResFavouriteDTO> dtoList = convertBatch(page.getContent());
        result.setResult(dtoList);
        return result;
    }

    /** Two bounded RPCs per page instead of two RPCs per row; owner scoping happens before this. */
    private List<ResFavouriteDTO> convertBatch(List<Favorite> rows) {
        if(rows.isEmpty()) return List.of();
        if(rows.size()>100) throw new IllegalArgumentException("Favorite display batch exceeds 100");
        var users=authServiceClient.getUserDisplay(rows.stream().map(Favorite::getCustomerId).distinct().toList())
                .stream().collect(Collectors.toMap(com.eatzy.common.dto.UserDisplay::id,java.util.function.Function.identity()));
        var restaurants=restaurantServiceClient.getRestaurantDisplay(rows.stream().map(Favorite::getRestaurantId).distinct().toList())
                .stream().collect(Collectors.toMap(com.eatzy.common.dto.RestaurantDisplay::id,java.util.function.Function.identity()));
        return rows.stream().map(f->{
            var dto=new ResFavouriteDTO(); dto.setId(f.getId());
            var user=users.get(f.getCustomerId());
            if(user!=null) { var customer=new ResFavouriteDTO.User(); customer.setId(user.id()); customer.setName(user.name()); dto.setCustomer(customer); }
            var r=restaurants.get(f.getRestaurantId());
            if(r!=null) {
                var restaurant=new ResFavouriteDTO.Restaurant(); restaurant.setId(r.id()); restaurant.setName(r.name());
                restaurant.setSlug(r.slug()); restaurant.setAddress(r.address()); restaurant.setDescription(r.description());
                restaurant.setStatus(r.status()); restaurant.setImageUrl(r.avatarUrl()); restaurant.setAverageRating(r.averageRating());
                restaurant.setRestaurantTypes(r.restaurantTypes().stream().map(t->{
                    var type=new ResFavouriteDTO.RestaurantType(); type.setId(t.id()); type.setName(t.name()); return type;
                }).toList()); dto.setRestaurant(restaurant);
            }
            return dto;
        }).toList();
    }
}
