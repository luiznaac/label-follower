package com.rafaelfo.labelfollower.usecases

// The cross-call transaction seam. Gateway methods keep their own self-contained transactions;
// this port owns scope spanning more than one call (recording + run completion). The database
// adapter implements it with Exposed's transaction, whose nested calls join the outer one.
interface UnitOfWork {

    fun <T> inTransaction(block: () -> T): T
}
