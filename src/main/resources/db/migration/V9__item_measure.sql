-- Items Square sells by weight or another measure (a pound of beef, a liter of oil) instead of by
-- the piece. ShelfLife counts batches in whole pieces, so until batches can be kept in weight these
-- items' Square sales, stock and waste must not be read as pieces.
--   measure_unit       short label of Square's unit, like 'lb', 'kg' or 'L'; NULL = sold by the piece
--   measure_precision  decimal places Square allows for that unit (0 to 5)
ALTER TABLE item ADD COLUMN measure_unit      VARCHAR(16);
ALTER TABLE item ADD COLUMN measure_precision INTEGER;
ALTER TABLE item ADD CONSTRAINT ck_item_measure CHECK (
    (measure_unit IS NULL AND measure_precision IS NULL)
    OR (measure_unit IS NOT NULL AND measure_precision BETWEEN 0 AND 5));
