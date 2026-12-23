package com.eatzy.auth.mapper;

import org.springframework.stereotype.Component;

import com.eatzy.auth.domain.User;
import com.eatzy.auth.domain.res.user.ResCreateUserDTO;
import com.eatzy.auth.domain.res.user.ResUpdateUserDTO;
import com.eatzy.auth.domain.res.user.ResUserDTO;

@Component
public class UserMapper {

    public ResUserDTO fromPage(com.eatzy.auth.domain.res.user.UserPageView user) {
        ResUserDTO dto = new ResUserDTO();
        dto.setId(user.getId());
        dto.setName(user.getName());
        dto.setEmail(user.getEmail());
        dto.setPhoneNumber(user.getPhoneNumber());
        dto.setGender(user.getGender());
        dto.setAddress(user.getAddress());
        dto.setAge(user.getAge());
        dto.setIsActive(user.getIsActive());
        dto.setCreatedAt(user.getCreatedAt());
        dto.setUpdatedAt(user.getUpdatedAt());
        if (user.getRole() != null) {
            var role = new ResUserDTO.Role();
            role.setId(user.getRole().getId());
            role.setName(user.getRole().getName());
            role.setActive(user.getRole().isActive());
            dto.setRole(role);
        }
        return dto;
    }

    public ResCreateUserDTO convertToResCreateUserDTO(User user) {
        if (user == null) return null;
        ResCreateUserDTO resUserDTO = new ResCreateUserDTO();
        ResCreateUserDTO.Role role = new ResCreateUserDTO.Role();
        resUserDTO.setId(user.getId());
        resUserDTO.setName(user.getName());
        resUserDTO.setEmail(user.getEmail());
        resUserDTO.setPhoneNumber(user.getPhoneNumber());
        resUserDTO.setGender(user.getGender());
        resUserDTO.setAddress(user.getAddress());
        resUserDTO.setAge(user.getAge());
        resUserDTO.setCreatedAt(user.getCreatedAt());
        if (user.getRole() != null) {
            role.setId(user.getRole().getId());
            role.setName(user.getRole().getName());
            resUserDTO.setRole(role);
        }
        return resUserDTO;
    }

    public ResUserDTO convertToResUserDTO(User user) {
        if (user == null) return null;
        ResUserDTO resUserDTO = new ResUserDTO();
        resUserDTO.setIsActive(user.getIsActive());
        ResUserDTO.Role role = new ResUserDTO.Role();
        resUserDTO.setId(user.getId());
        resUserDTO.setName(user.getName());
        resUserDTO.setEmail(user.getEmail());
        resUserDTO.setPhoneNumber(user.getPhoneNumber());
        resUserDTO.setGender(user.getGender());
        resUserDTO.setAddress(user.getAddress());
        resUserDTO.setAge(user.getAge());
        resUserDTO.setCreatedAt(user.getCreatedAt());
        resUserDTO.setUpdatedAt(user.getUpdatedAt());
        if (user.getRole() != null) {
            role.setId(user.getRole().getId());
            role.setName(user.getRole().getName());
            role.setActive(user.getRole().isActive());
            resUserDTO.setRole(role);
        }
        return resUserDTO;
    }

    public ResUpdateUserDTO convertToResUpdateUserDTO(User user) {
        if (user == null) return null;
        ResUpdateUserDTO resUserDTO = new ResUpdateUserDTO();
        ResUpdateUserDTO.Role role = new ResUpdateUserDTO.Role();
        resUserDTO.setId(user.getId());
        resUserDTO.setName(user.getName());
        resUserDTO.setPhoneNumber(user.getPhoneNumber());
        resUserDTO.setGender(user.getGender());
        resUserDTO.setAddress(user.getAddress());
        resUserDTO.setAge(user.getAge());
        resUserDTO.setUpdatedAt(user.getUpdatedAt());
        if (user.getRole() != null) {
            role.setId(user.getRole().getId());
            role.setName(user.getRole().getName());
            resUserDTO.setRole(role);
        }
        return resUserDTO;
    }
}
