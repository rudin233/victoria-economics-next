CREATE TABLE p20_route (
    shipment TEXT NOT NULL REFERENCES p06_shipment(id), edge INTEGER NOT NULL CHECK(edge BETWEEN 1 AND 3),
    PRIMARY KEY(shipment,edge)
) STRICT;
