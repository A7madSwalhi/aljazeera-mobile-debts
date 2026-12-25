package com.aljazeera.debts.products;

/** A checked photo, ready to store: both sizes are new JPEG files without any metadata. */
record ProductImage(byte[] full, byte[] thumbnail) {}
