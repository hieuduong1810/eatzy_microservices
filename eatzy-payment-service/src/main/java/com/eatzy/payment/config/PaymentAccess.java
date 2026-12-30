package com.eatzy.payment.config;

import com.eatzy.common.util.SecurityUtils;
import com.eatzy.payment.repository.WalletRepository;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component("paymentAccess")
public class PaymentAccess {
    private final WalletRepository wallets;
    public PaymentAccess(WalletRepository wallets) { this.wallets = wallets; }
    public boolean canReadWallet(Long id) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || id == null) return false;
        if (authentication.getAuthorities().stream().anyMatch(a -> "AREA_FINANCE".equals(a.getAuthority()))) return true;
        try {
            Long caller = SecurityUtils.getCurrentUserId();
            return wallets.findById(id).map(wallet -> caller.equals(wallet.getUserId())).orElse(false);
        } catch (Exception e) { return false; }
    }
}
