package com.eatzy.auth.service;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.eatzy.auth.domain.Address;
import com.eatzy.auth.domain.User;
import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.auth.domain.res.address.ResAddressDTO;
import com.eatzy.auth.repository.AddressRepository;
import com.eatzy.auth.mapper.AddressMapper;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.common.exception.IdInvalidException;

@Service
@Transactional(readOnly = true)
public class AddressService {
    private final AddressRepository addressRepository;
    private final UserService userService;
    private final AddressMapper addressMapper;

    public AddressService(AddressRepository addressRepository, UserService userService, AddressMapper addressMapper) {
        this.addressRepository = addressRepository;
        this.userService = userService;
        this.addressMapper = addressMapper;
    }

    public Address getAddressById(Long id) {
        Optional<Address> addressOpt = this.addressRepository.findById(id);
        return addressOpt.orElse(null);
    }

    public List<Address> getAddressesByCustomerId(Long customerId) {
        return this.addressRepository.findByCustomerId(customerId);
    }

    @Transactional(rollbackFor = Exception.class)
    public Address createAddress(Address address) throws IdInvalidException {
        if (address.getId() != null) throw new IdInvalidException("New records must not include an ID");
        // check customer exists
        if (address.getCustomer() != null) {
            User customer = this.userService.getUserById(address.getCustomer().getId());
            if (customer == null) {
                throw new IdInvalidException("Customer not found with id: " + address.getCustomer().getId());
            }
            address.setCustomer(customer);
        } else {
            throw new IdInvalidException("Customer is required");
        }

        return addressRepository.save(address);
    }

    @Transactional(rollbackFor = Exception.class)
    public Address updateAddress(Address address) throws IdInvalidException {
        // check id
        Address currentAddress = addressRepository.findLockedById(address.getId()).orElse(null);
        if (currentAddress == null) {
            throw new IdInvalidException("Address not found with id: " + address.getId());
        }

        // update fields
        if (address.getAddressLine() != null) {
            currentAddress.setAddressLine(address.getAddressLine());
        }
        if (address.getLatitude() != null) {
            currentAddress.setLatitude(address.getLatitude());
        }
        if (address.getLongitude() != null) {
            currentAddress.setLongitude(address.getLongitude());
        }
        if (address.getLabel() != null) {
            currentAddress.setLabel(address.getLabel());
        }
        if (address.getCustomer() != null) {
            User customer = this.userService.getUserById(address.getCustomer().getId());
            if (customer == null) {
                throw new IdInvalidException("Customer not found with id: " + address.getCustomer().getId());
            }
            currentAddress.setCustomer(customer);
        }

        return addressRepository.save(currentAddress);
    }

    public ResultPaginationDTO getAllAddresses(Specification<Address> spec, Pageable pageable) {
        Page<Address> page = this.addressRepository.findAll(spec, pageable);
        ResultPaginationDTO result = new ResultPaginationDTO();
        ResultPaginationDTO.Meta meta = new ResultPaginationDTO.Meta();
        meta.setPage(pageable.getPageNumber() + 1);
        meta.setPageSize(pageable.getPageSize());
        meta.setTotal(page.getTotalElements());
        meta.setPages(page.getTotalPages());
        result.setMeta(meta);

        List<ResAddressDTO> dtoList = page.getContent().stream()
                .map(addressMapper::convertToDTO)
                .collect(Collectors.toList());
        result.setResult(dtoList);
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteAddress(Long id) throws IdInvalidException {
        Address address=addressRepository.findLockedById(id)
            .orElseThrow(()->new IdInvalidException("Address not found"));
        this.addressRepository.delete(address);
    }

    // Methods for current logged-in user

    public List<ResAddressDTO> getCurrentUserAddresses() throws IdInvalidException {
        String userEmail = SecurityUtils.getCurrentUserLogin()
                .orElseThrow(() -> new IdInvalidException("No authenticated user found"));

        User user = this.userService.handleGetUserByUsername(userEmail);
        if (user == null) {
            throw new IdInvalidException("User not found with email: " + userEmail);
        }

        List<Address> addresses = this.addressRepository.findByCustomerId(user.getId());
        return addresses.stream()
                .map(addressMapper::convertToDTO)
                .collect(Collectors.toList());
    }

    public ResAddressDTO getCurrentUserAddressById(Long id) throws IdInvalidException {
        String userEmail = SecurityUtils.getCurrentUserLogin()
                .orElseThrow(() -> new IdInvalidException("No authenticated user found"));

        User user = this.userService.handleGetUserByUsername(userEmail);
        if (user == null) {
            throw new IdInvalidException("User not found with email: " + userEmail);
        }

        Address address = addressRepository.findByIdAndCustomerId(id,user.getId())
            .orElseThrow(()->new IdInvalidException("Address not found or inaccessible"));

        return addressMapper.convertToDTO(address);
    }

    @Transactional(rollbackFor = Exception.class)
    public Address createCurrentUserAddress(Address address) throws IdInvalidException {
        if (address.getId() != null) throw new IdInvalidException("New records must not include an ID");
        String userEmail = SecurityUtils.getCurrentUserLogin()
                .orElseThrow(() -> new IdInvalidException("No authenticated user found"));

        User user = this.userService.handleGetUserByUsername(userEmail);
        if (user == null) {
            throw new IdInvalidException("User not found with email: " + userEmail);
        }

        address.setCustomer(user);
        return addressRepository.save(address);
    }

    @Transactional(rollbackFor = Exception.class)
    public Address updateCurrentUserAddress(Long id, Address address) throws IdInvalidException {
        String userEmail = SecurityUtils.getCurrentUserLogin()
                .orElseThrow(() -> new IdInvalidException("No authenticated user found"));

        User user = this.userService.handleGetUserByUsername(userEmail);
        if (user == null) {
            throw new IdInvalidException("User not found with email: " + userEmail);
        }

        Address currentAddress = addressRepository.findLockedByIdAndCustomerId(id,user.getId())
            .orElseThrow(()->new IdInvalidException("Address not found or inaccessible"));

        // Update fields
        if (address.getAddressLine() != null) {
            currentAddress.setAddressLine(address.getAddressLine());
        }
        if (address.getLatitude() != null) {
            currentAddress.setLatitude(address.getLatitude());
        }
        if (address.getLongitude() != null) {
            currentAddress.setLongitude(address.getLongitude());
        }
        if (address.getLabel() != null) {
            currentAddress.setLabel(address.getLabel());
        }

        return addressRepository.save(currentAddress);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteCurrentUserAddress(Long id) throws IdInvalidException {
        String userEmail = SecurityUtils.getCurrentUserLogin()
                .orElseThrow(() -> new IdInvalidException("No authenticated user found"));

        User user = this.userService.handleGetUserByUsername(userEmail);
        if (user == null) {
            throw new IdInvalidException("User not found with email: " + userEmail);
        }

        Address address = addressRepository.findLockedByIdAndCustomerId(id,user.getId())
            .orElseThrow(()->new IdInvalidException("Address not found or inaccessible"));
        this.addressRepository.delete(address);
    }
}
