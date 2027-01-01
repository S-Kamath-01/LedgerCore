package com.sumanth.ledgercore.controller;

import com.sumanth.ledgercore.dto.Reports.*;
import com.sumanth.ledgercore.service.ReportService;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import static org.springframework.format.annotation.DateTimeFormat.ISO.DATE;

@RestController
@RequestMapping("/api/v1")
public class ReportController {
    private final ReportService service;
    public ReportController(ReportService service) { this.service = service; }

    @GetMapping("/accounts/{id}/summary")
    public Summary summary(@PathVariable("id") long id) { return service.summary(id); }

    @GetMapping("/accounts/{id}/transaction-total")
    public Total total(@PathVariable("id") long id,
            @RequestParam(value="type",required=false) String type,
            @RequestParam(value="from",required=false) @DateTimeFormat(iso=DATE) LocalDate from,
            @RequestParam(value="until",required=false) @DateTimeFormat(iso=DATE) LocalDate until) {
        return service.total(id,type,from,until);
    }

    @GetMapping("/accounts/{id}/transactions")
    public Slice<Movement> history(@PathVariable("id") long id,
            @RequestParam(value="type",required=false) String type,
            @RequestParam(value="from",required=false) @DateTimeFormat(iso=DATE) LocalDate from,
            @RequestParam(value="until",required=false) @DateTimeFormat(iso=DATE) LocalDate until,
            @RequestParam(value="page",defaultValue="0") int page,
            @RequestParam(value="size",defaultValue="20") int size) {
        return service.history(id,type,from,until,page,size);
    }

    @GetMapping("/ledger")
    public Slice<Entry> ledger(@RequestParam(value="paymentId",required=false) Long paymentId,
            @RequestParam(value="page",defaultValue="0") int page,
            @RequestParam(value="size",defaultValue="20") int size) {
        return service.ledger(paymentId,page,size);
    }

    @GetMapping("/audit")
    public Slice<Event> audit(@RequestParam(value="paymentId",required=false) Long paymentId,
            @RequestParam(value="page",defaultValue="0") int page,
            @RequestParam(value="size",defaultValue="20") int size) {
        return service.audit(paymentId,page,size);
    }
}
