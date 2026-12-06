package com.projet.benevoles;

import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/benevoles")
public class BenevoleController {

    private final BenevoleRepository repository;
    private final BenevoleEventPublisher eventPublisher;

    public BenevoleController(BenevoleRepository repository, BenevoleEventPublisher eventPublisher) {
        this.repository = repository;
        this.eventPublisher = eventPublisher;
    }

    @GetMapping
    public List<Benevole> getBenevoles() {
        return repository.findAll();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Benevole ajouterBenevole(@Valid @RequestBody Benevole benevole) {
        Benevole saved = repository.save(benevole);
        eventPublisher.publish("BENEVOLE_INSCRIT", Map.of("benevole", saved.toString()));
        return saved;
    }
}
