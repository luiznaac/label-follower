package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.usecases.UnitOfWork
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.springframework.stereotype.Component

@Component
class ExposedUnitOfWork : UnitOfWork {

    override fun <T> inTransaction(block: () -> T): T = transaction { block() }
}
