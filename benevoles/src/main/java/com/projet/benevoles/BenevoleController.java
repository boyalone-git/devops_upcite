package com.projet.benevoles;

import jakarta.validation.Valid;
import java.util.LinkedHashMap;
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
        // 1. Persistance dans PostgreSQL
        Benevole saved = repository.save(benevole);

        // 2. Publication de l'événement BENEVOLE_INSCRIT dans Redis
        Map<String, String> data = new LinkedHashMap<>();
        data.put("id", saved.getId());
        data.put("nom", saved.getNom());
        data.put("role", saved.getRole());
        eventPublisher.publish("BENEVOLE_INSCRIT", data);

        return saved;
    }
}
