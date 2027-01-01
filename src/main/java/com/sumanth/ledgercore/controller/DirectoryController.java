package com.sumanth.ledgercore.controller;

import com.sumanth.ledgercore.dto.DirectoryRows.*;
import com.sumanth.ledgercore.dto.Reports.Slice;
import com.sumanth.ledgercore.service.DirectoryService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class DirectoryController {
    private final DirectoryService service;
    public DirectoryController(DirectoryService service) { this.service = service; }

    @GetMapping("/overview")
    public BankTotals totals() { return service.totals(); }

    @GetMapping("/accounts")
    public Slice<AccountItem> accounts(@RequestParam(value="q",defaultValue="") String q,
            @RequestParam(value="page",defaultValue="0") int page) { return service.accounts(q,page); }

    @GetMapping("/customers")
    public Slice<CustomerItem> customers(@RequestParam(value="q",defaultValue="") String q,
            @RequestParam(value="page",defaultValue="0") int page) { return service.customers(q,page); }
}
