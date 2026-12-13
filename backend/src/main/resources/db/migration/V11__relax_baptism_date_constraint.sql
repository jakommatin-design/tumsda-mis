ALTER TABLE people
    DROP CHECK chk_people_baptism_date,
    ADD CONSTRAINT chk_people_baptism_date CHECK (
        baptism_status = 'BAPTIZED' OR baptism_date IS NULL
    );
