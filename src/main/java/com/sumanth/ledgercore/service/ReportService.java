package com.sumanth.ledgercore.service;

import com.sumanth.ledgercore.dto.Reports.*;
import com.sumanth.ledgercore.repository.ReportRepository;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

@Service
@Transactional(readOnly=true)
@PreAuthorize("hasAnyRole('ADMIN','CUSTOMER')")
public class ReportService {
    private final AccountService accounts;
    private final ReportRepository reports;
    public ReportService(AccountService accounts, ReportRepository reports) {
        this.accounts = accounts;
        this.reports = reports;
    }

    public Summary summary(long id) {
        accounts.details(id);
        return reports.summary(id);
    }

    public Total total(long id, String type, LocalDate from, LocalDate until) {
        accounts.details(id);
        return reports.total(id, normalize(type,from,until), midnight(from), midnight(until));
    }

    public Slice<Movement> history(long id, String type, LocalDate from, LocalDate until, int page, int size) {
        validatePage(page,size,null);
        accounts.details(id);
        return reports.history(id,normalize(type,from,until),midnight(from),midnight(until),page,size);
    }

    @PreAuthorize("hasRole('ADMIN')")
    public Slice<Entry> ledger(Long paymentId, int page, int size) {
        validatePage(page,size,paymentId);
        return reports.ledger(paymentId,page,size);
    }

    @PreAuthorize("hasRole('ADMIN')")
    public Slice<Event> audit(Long paymentId, int page, int size) {
        validatePage(page,size,paymentId);
        return reports.audit(paymentId,page,size);
    }

    private void validatePage(int page, int size, Long paymentId) {
        if (page < 0 || size < 1 || size > 100 || (paymentId != null && paymentId <= 0))
            throw new ResponseStatusException(BAD_REQUEST,"Invalid page, size or payment ID");
    }

    private String normalize(String type, LocalDate from, LocalDate until) {
        if (from != null && until != null && !from.isBefore(until))
            throw new ResponseStatusException(BAD_REQUEST,"until must follow from");
        if (type == null) return null;
        String value = type.strip().toUpperCase(Locale.ROOT);
        if (!Set.of("DEPOSIT","WITHDRAWAL","TRANSFER").contains(value))
            throw new ResponseStatusException(BAD_REQUEST,"Invalid payment type");
        return value;
    }

    private String midnight(LocalDate day) {
        if (day == null) return null;
        if (day.getYear() < 1 || day.getYear() > 9999) throw new ResponseStatusException(BAD_REQUEST);
        return day + " 00:00:00 +05:30";
    }
}
