package com.aquaflow.delivery;

import com.aquaflow.delivery.api.DeliveryDtos.*;
import com.aquaflow.delivery.application.DeliveryService;
import com.aquaflow.shared.api.ConflictException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import com.aquaflow.auth.domain.User;
import com.aquaflow.auth.security.AuthUserDetails;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "app.jwt.secret=test-test-test-test-test-test-test-test")
@EnabledIfEnvironmentVariable(named = "DB_URL", matches = ".+")
@Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
@AutoConfigureMockMvc
class DeliveryPostgresIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired com.aquaflow.payment.PaymentService payments;

    @Test void driverAndOfficeCollectionsShareTheSameOutstandingBalance() {
        jdbc.update("UPDATE orders SET subtotal=30000 WHERE id=?",orderId);
        long trip=service.create(new CreateTripRequest(driverId,null),ownerId,true).id();
        service.addOrder(trip,new AddOrderRequest(orderId),ownerId,true);
        service.dispatch(trip,ownerId,true);
        service.start(trip,driverId,false);
        service.collect(trip,orderId,new CollectionRequest(UUID.randomUUID(),new BigDecimal("10000"),"CASH",0),driverId,false);
        assertThat(payments.payments(orderId).balance().due()).isEqualByComparingTo("20000");
        assertThat(payments.payments(orderId).payments().getFirst().source()).isEqualTo("DELIVERY");
        payments.create(orderId,ownerId,new com.aquaflow.payment.PaymentDtos.Create(UUID.randomUUID(),new BigDecimal("20000"),"IN","BANK_TRANSFER",null,null));
        assertThat(service.collections(trip,driverId,false).balances().getFirst().due()).isZero();
        assertThatThrownBy(()->service.collect(trip,orderId,new CollectionRequest(UUID.randomUUID(),BigDecimal.ONE,"CASH",0),driverId,false)).isInstanceOf(ConflictException.class);
    }
    @Autowired DeliveryService service;
    @Autowired MockMvc mvc;
    @Autowired com.aquaflow.delivery.application.DeliveryAssignmentService assignmentService;
    @Autowired com.aquaflow.delivery.application.DeliveryBottleService deliveryBottles;
    @Autowired com.aquaflow.bottle.BottleLedgerService bottleLedger;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;

    private long[] bottleCustomer() {
        long customer=jdbc.queryForObject("INSERT INTO customers(full_name) VALUES ('Bottle delivery customer') RETURNING id",Long.class);
        long type=jdbc.queryForObject("INSERT INTO bottle_types(name,deposit_unit_amount) VALUES (?,50000) RETURNING id",Long.class,"Delivery-"+UUID.randomUUID());
        jdbc.update("UPDATE products SET bottle_type_id=? WHERE id=?",type,productId);
        jdbc.update("UPDATE orders SET customer_id=? WHERE id=?",customer,orderId);
        return new long[]{customer,type};
    }

    private com.aquaflow.delivery.application.DeliveryBottleService.ReturnRequest bottleReturn(long type,int quantity) {
        return new com.aquaflow.delivery.application.DeliveryBottleService.ReturnRequest(UUID.randomUUID(),List.of(new com.aquaflow.delivery.application.DeliveryBottleService.ReturnLine(type,quantity)));
    }

    @Test void deliveredBottlesUseDepartureSnapshotAndReturnsUpdateLedgerAndSettlementExactlyOnce() throws Exception {
        var ids=bottleCustomer();
        long trip=service.create(new CreateTripRequest(driverId,null),ownerId,true).id();
        long assignment=service.addOrder(trip,new AddOrderRequest(orderId),ownerId,true).orders().getFirst().id();
        dispatch(trip); service.start(trip,driverId,false);
        jdbc.update("UPDATE bottle_types SET deposit_unit_amount=99000 WHERE id=?",ids[1]);
        assertThat(bottleLedger.ledger(ids[0]).balance().bottlesHeld()).isZero();
        assertThatThrownBy(()->deliveryBottles.receive(assignment,driverId,false,bottleReturn(ids[1],1))).isInstanceOf(com.aquaflow.shared.api.ConflictException.class);
        service.recordResult(trip,orderId,new DeliveryResultRequest(Outcome.SUCCESS,"Recipient",null,null),driverId,false);
        assertThat(bottleLedger.ledger(ids[0]).balance().bottlesHeld()).isEqualTo(2);
        assertThat(bottleLedger.ledger(ids[0]).balance().requiredDeposit()).isEqualByComparingTo("100000");
        assertThatThrownBy(()->service.recordResult(trip,orderId,new DeliveryResultRequest(Outcome.SUCCESS,"Recipient",null,null),driverId,false)).isInstanceOf(com.aquaflow.shared.api.ConflictException.class);
        var request=bottleReturn(ids[1],1);
        deliveryBottles.receive(assignment,driverId,false,request);
        deliveryBottles.receive(assignment,driverId,false,request);
        assertThat(bottleLedger.ledger(ids[0]).balance().bottlesHeld()).isEqualTo(1);
        assertThat(bottleLedger.ledger(ids[0]).balance().requiredDeposit()).isEqualByComparingTo("50000");
        assertThat(service.collections(trip,driverId,false).bottlesExpected()).isEqualTo(1);
        assertThat(service.collections(trip,driverId,false).cashExpected()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payments WHERE order_id=?",Long.class,orderId)).isZero();
        assertThat(jdbc.queryForObject("SELECT payment_status FROM orders WHERE id=?",String.class,orderId)).isEqualTo("UNPAID");
        assertThatThrownBy(()->deliveryBottles.receive(assignment,driverId,false,bottleReturn(ids[1],2))).isInstanceOf(com.aquaflow.shared.api.ConflictException.class);
        String path="/api/v1/delivery/assignments/"+assignment;
        mvc.perform(get(path+"/bottles").with(actor(otherDriverId,"DELIVERY_STAFF"))).andExpect(status().isForbidden());
        mvc.perform(get(path+"/bottles").with(actor(driverId,"DELIVERY_STAFF"))).andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].returned").value(1));
        mvc.perform(post(path+"/bottle-returns").with(actor(ownerId,"CUSTOMER")).contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mvc.perform(post(path+"/bottle-returns").with(actor(driverId,"DELIVERY_STAFF")).contentType("application/json").content("{\"requestId\":\""+UUID.randomUUID()+"\",\"lines\":[{\"bottleTypeId\":"+ids[1]+",\"quantity\":-1}]}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post(path+"/bottle-returns").with(actor(driverId,"DELIVERY_STAFF")).contentType("application/json").content("{\"requestId\":\""+UUID.randomUUID()+"\",\"lines\":[{\"bottleTypeId\":"+ids[1]+",\"quantity\":1}]}"))
            .andExpect(status().isCreated()).andExpect(header().string("Location",org.hamcrest.Matchers.startsWith(path+"/bottle-returns/")));
        mvc.perform(get(path+"/bottle-returns/"+request.requestId()).with(actor(driverId,"DELIVERY_STAFF"))).andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].quantity").value(1));
        service.settle(trip,new SettleTripRequest(BigDecimal.ZERO,BigDecimal.ZERO,2,2,null),ownerId,true);
        deliveryBottles.receive(assignment,driverId,false,request); // retry remains safe after settlement
        assertThat(bottleLedger.ledger(ids[0]).balance().bottlesHeld()).isZero();
        assertThat(bottleLedger.ledger(ids[0]).balance().depositHeld()).isZero();
    }

    @Test void customerCanAlsoReturnBottlesOwedFromEarlierOrders() {
        var ids=bottleCustomer();
        jdbc.update("UPDATE orders SET subtotal=30000 WHERE id=?",orderId);
        bottleLedger.create(ids[0],ownerId,true,new com.aquaflow.bottle.BottleLedgerDtos.Create(UUID.randomUUID(),"GIVE",ids[1],3,null,"Vỏ giao từ đơn trước"));
        long trip=service.create(new CreateTripRequest(driverId,null),ownerId,true).id();
        long assignment=service.addOrder(trip,new AddOrderRequest(orderId),ownerId,true).orders().getFirst().id();
        dispatch(trip); service.start(trip,driverId,false);
        // Trước khi giao đã biết khách trả được tối đa: 3 vỏ nợ cũ + 2 vỏ của đơn này.
        assertThat(deliveryBottles.view(assignment,driverId,false).lines().getFirst().returnable()).isEqualTo(5);
        service.recordResult(trip,orderId,new DeliveryResultRequest(Outcome.SUCCESS,"Recipient",null,null),driverId,false);
        assertThatThrownBy(()->deliveryBottles.receive(assignment,driverId,false,bottleReturn(ids[1],6)))
            .isInstanceOf(ConflictException.class).hasMessageContaining("5 vỏ");
        deliveryBottles.receive(assignment,driverId,false,bottleReturn(ids[1],5));
        assertThat(bottleLedger.ledger(ids[0]).balance().bottlesHeld()).isZero();
        assertThat(deliveryBottles.view(assignment,driverId,false).lines().getFirst().returnable()).isZero();
        assertThat(deliveryBottles.depositShortfall(assignment)).isZero();
        // Thu tiền hàng sau khi nhận dư vỏ vẫn ghi được, và số vỏ phải nộp gồm cả vỏ cũ.
        service.collect(trip,orderId,new CollectionRequest(UUID.randomUUID(),new BigDecimal("30000"),"CASH",0),driverId,false);
        assertThat(service.collections(trip,driverId,false).bottlesExpected()).isEqualTo(5);
        service.settle(trip,new SettleTripRequest(new BigDecimal("30000"),new BigDecimal("30000"),5,5,null),ownerId,true);
        assertThat(service.get(trip,ownerId,true).status()).isEqualTo("COMPLETED");
    }

    @Test void depositForUnreturnedBottlesGoesToCustomerLedgerAndSettlement() throws Exception {
        var ids=bottleCustomer();
        long trip=service.create(new CreateTripRequest(driverId,null),ownerId,true).id();
        long assignment=service.addOrder(trip,new AddOrderRequest(orderId),ownerId,true).orders().getFirst().id();
        dispatch(trip); service.start(trip,driverId,false);
        jdbc.update("UPDATE bottle_types SET deposit_unit_amount=99000 WHERE id=?",ids[1]);
        // Chưa giao thành công thì chưa có vỏ nào để thu cọc.
        assertThatThrownBy(()->service.collect(trip,orderId,new CollectionRequest(UUID.randomUUID(),BigDecimal.ZERO,"CASH",0,new BigDecimal("50000")),driverId,false))
            .isInstanceOf(ConflictException.class);
        service.recordResult(trip,orderId,new DeliveryResultRequest(Outcome.SUCCESS,"Recipient",null,null),driverId,false);
        deliveryBottles.receive(assignment,driverId,false,bottleReturn(ids[1],1));
        // Giao 2, khách đổi 1: còn 1 vỏ × 50.000 (mức cọc chốt lúc khởi hành, không theo giá mới 99.000).
        assertThat(deliveryBottles.depositShortfall(assignment)).isEqualByComparingTo("50000");
        assertThatThrownBy(()->service.collect(trip,orderId,new CollectionRequest(UUID.randomUUID(),BigDecimal.ZERO,"CASH",0,new BigDecimal("50001")),driverId,false))
            .isInstanceOf(ConflictException.class);
        var request=new CollectionRequest(UUID.randomUUID(),BigDecimal.ZERO,"CASH",0,new BigDecimal("50000"));
        service.collect(trip,orderId,request,driverId,false);
        service.collect(trip,orderId,request,driverId,false); // gửi lại cùng requestId không ghi hai lần
        assertThat(bottleLedger.ledger(ids[0]).balance().depositHeld()).isEqualByComparingTo("50000");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM deposit_transactions WHERE customer_id=? AND order_id=? AND direction='COLLECT'",Long.class,ids[0],orderId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payments WHERE order_id=?",Long.class,orderId)).isZero();
        assertThat(deliveryBottles.depositShortfall(assignment)).isZero();
        assertThatThrownBy(()->service.collect(trip,orderId,new CollectionRequest(UUID.randomUUID(),BigDecimal.ZERO,"CASH",0,BigDecimal.ONE),driverId,false))
            .isInstanceOf(ConflictException.class);
        var collections=service.collections(trip,driverId,false);
        assertThat(collections.depositExpected()).isEqualByComparingTo("50000");
        assertThat(collections.cashExpected()).isZero();
        assertThat(collections.receipts()).anyMatch(r->r.depositAmount().compareTo(new BigDecimal("50000"))==0);
        assertThatThrownBy(()->service.settle(trip,new SettleTripRequest(BigDecimal.ZERO,BigDecimal.ZERO,1,1,null),ownerId,true))
            .isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->service.settle(trip,new SettleTripRequest(BigDecimal.ZERO,BigDecimal.ZERO,1,1,null,new BigDecimal("50000"),new BigDecimal("40000")),ownerId,true))
            .isInstanceOf(com.aquaflow.shared.api.BadRequestException.class);
        var settled=service.settle(trip,new SettleTripRequest(BigDecimal.ZERO,BigDecimal.ZERO,1,1,"Thiếu 10.000 cọc",new BigDecimal("50000"),new BigDecimal("40000")),ownerId,true);
        assertThat(settled.settlement().depositReported()).isEqualByComparingTo("50000");
        assertThat(settled.settlement().depositConfirmed()).isEqualByComparingTo("40000");
    }

    @Test void bottleReturnRollbackAndConcurrencyProtectCustomerAndTripTotals() throws Exception {
        var ids=bottleCustomer();
        long trip=service.create(new CreateTripRequest(driverId,null),ownerId,true).id();
        long assignment=service.addOrder(trip,new AddOrderRequest(orderId),ownerId,true).orders().getFirst().id();
        dispatch(trip); service.start(trip,driverId,false);
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(tx->{
            service.recordResult(trip,orderId,new DeliveryResultRequest(Outcome.SUCCESS,"Recipient",null,null),driverId,false); tx.setRollbackOnly();
        });
        assertThat(bottleLedger.ledger(ids[0]).balance().bottlesHeld()).isZero();
        assertThat(assignmentService.attempts(assignment,driverId,false)).isEmpty();
        service.recordResult(trip,orderId,new DeliveryResultRequest(Outcome.SUCCESS,"Recipient",null,null),driverId,false);
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(tx->{ deliveryBottles.receive(assignment,driverId,false,bottleReturn(ids[1],1)); tx.setRollbackOnly(); });
        assertThat(bottleLedger.ledger(ids[0]).balance().bottlesHeld()).isEqualTo(2);
        assertThat(service.collections(trip,driverId,false).receipts()).isEmpty();
        var barrier=new java.util.concurrent.CyclicBarrier(2);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Boolean> action=()->{ barrier.await(); try { deliveryBottles.receive(assignment,driverId,false,bottleReturn(ids[1],2)); return true; } catch(com.aquaflow.shared.api.ConflictException e) { return false; } };
            var a=pool.submit(action); var b=pool.submit(action);
            assertThat(List.of(a.get(10,java.util.concurrent.TimeUnit.SECONDS),b.get(10,java.util.concurrent.TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
        }
        assertThat(bottleLedger.ledger(ids[0]).balance().bottlesHeld()).isZero();
        assertThat(service.collections(trip,driverId,false).bottlesExpected()).isEqualTo(2);
    }

    @Test void multipleBottleTypesRemainSeparateAndReplayIgnoresInputOrdering() {
        var ids=bottleCustomer();
        long secondType=jdbc.queryForObject("INSERT INTO bottle_types(name,deposit_unit_amount) VALUES (?,70000) RETURNING id",Long.class,"Second-"+UUID.randomUUID());
        long secondProduct=jdbc.queryForObject("INSERT INTO products(sku,name,unit,sale_price,bottle_type_id) VALUES (?,'Second water','binh',15000,?) RETURNING id",Long.class,UUID.randomUUID().toString(),secondType);
        long secondBatch=jdbc.queryForObject("INSERT INTO product_batches(product_id,lot_code,expires_on) VALUES (?,?,?) RETURNING id",Long.class,secondProduct,UUID.randomUUID().toString(),LocalDate.now().plusDays(60));
        long secondItem=jdbc.queryForObject("INSERT INTO order_items(order_id,product_id,quantity,unit_price,line_total) VALUES (?,?,1,15000,15000) RETURNING id",Long.class,orderId,secondProduct);
        jdbc.update("INSERT INTO inventory_balances(batch_id,on_hand,reserved) VALUES (?,1,1)",secondBatch);
        jdbc.update("INSERT INTO stock_reservations(order_item_id,batch_id,quantity_reserved) VALUES (?,?,1)",secondItem,secondBatch);
        long trip=service.create(new CreateTripRequest(driverId,null),ownerId,true).id();
        long assignment=service.addOrder(trip,new AddOrderRequest(orderId),ownerId,true).orders().getFirst().id();
        dispatch(trip); service.start(trip,driverId,false);
        jdbc.update("UPDATE products SET bottle_type_id=? WHERE id=?",ids[1],secondProduct);
        service.recordResult(trip,orderId,new DeliveryResultRequest(Outcome.SUCCESS,"Recipient",null,null),driverId,false);
        assertThat(deliveryBottles.view(assignment,driverId,false).lines()).hasSize(2);
        assertThat(bottleLedger.ledger(ids[0]).balance().requiredDeposit()).isEqualByComparingTo("170000");
        assertThatThrownBy(()->deliveryBottles.receive(assignment,driverId,false,bottleReturn(secondType,2))).isInstanceOf(com.aquaflow.shared.api.ConflictException.class);
        assertThatThrownBy(()->deliveryBottles.receive(assignment,driverId,false,bottleReturn(Long.MAX_VALUE,1))).isInstanceOf(com.aquaflow.shared.api.BadRequestException.class);
        var first=new com.aquaflow.delivery.application.DeliveryBottleService.ReturnLine(ids[1],1);
        var second=new com.aquaflow.delivery.application.DeliveryBottleService.ReturnLine(secondType,1);
        var request=new com.aquaflow.delivery.application.DeliveryBottleService.ReturnRequest(UUID.randomUUID(),List.of(first,second));
        assertThatThrownBy(()->deliveryBottles.receive(assignment,driverId,false,new com.aquaflow.delivery.application.DeliveryBottleService.ReturnRequest(UUID.randomUUID(),List.of(first,first))))
            .isInstanceOf(com.aquaflow.shared.api.BadRequestException.class);
        deliveryBottles.receive(assignment,driverId,false,request);
        deliveryBottles.receive(assignment,driverId,false,new com.aquaflow.delivery.application.DeliveryBottleService.ReturnRequest(request.requestId(),List.of(second,first)));
        assertThat(bottleLedger.ledger(ids[0]).balance().bottlesHeld()).isEqualTo(1);
        assertThat(bottleLedger.ledger(ids[0]).balance().requiredDeposit()).isEqualByComparingTo("50000");
        assertThat(service.collections(trip,driverId,false).bottlesExpected()).isEqualTo(2);
        assertThat(deliveryBottles.view(assignment,driverId,false).receipts()).hasSize(2);
        assertThatThrownBy(()->deliveryBottles.receive(assignment,driverId,false,new com.aquaflow.delivery.application.DeliveryBottleService.ReturnRequest(request.requestId(),List.of(first))))
            .isInstanceOf(com.aquaflow.shared.api.ConflictException.class);
    }

    @Test void olderTripsAreNotBackfilledAndUntypedReturnsAreRejected() {
        var ids=bottleCustomer();
        long trip=service.create(new CreateTripRequest(driverId,null),ownerId,true).id();
        long assignment=service.addOrder(trip,new AddOrderRequest(orderId),ownerId,true).orders().getFirst().id();
        dispatch(trip); service.start(trip,driverId,false);
        jdbc.update("DELETE FROM delivery_bottle_lines WHERE assignment_id=?",assignment);
        jdbc.update("DELETE FROM delivery_bottle_manifests WHERE assignment_id=?",assignment);
        service.recordResult(trip,orderId,new DeliveryResultRequest(Outcome.SUCCESS,"Recipient",null,null),driverId,false);
        assertThat(deliveryBottles.view(assignment,driverId,false).tracked()).isFalse();
        assertThat(bottleLedger.ledger(ids[0]).entries()).isEmpty();
        assertThatThrownBy(()->service.collect(trip,orderId,new CollectionRequest(UUID.randomUUID(),BigDecimal.ZERO,"CASH",1),driverId,false)).isInstanceOf(com.aquaflow.shared.api.BadRequestException.class);
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void assignmentRestContractRejectsDuplicateDispatchAndRequiresReturnBeforeRedelivery() throws Exception {
        var bottleIds=bottleCustomer();
        long trip = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        long assignment = service.addOrder(trip, new AddOrderRequest(orderId), ownerId, true).orders().getFirst().id();
        String base = "/api/v1/delivery/assignments/" + assignment;
        mvc.perform(post(base + "/dispatch")).andExpect(status().isUnauthorized());
        mvc.perform(post(base + "/dispatch").with(actor(driverId, "DELIVERY_STAFF"))).andExpect(status().isForbidden());
        mvc.perform(post(base + "/dispatch").with(actor(ownerId, "SALES_STAFF")))
            .andExpect(status().isCreated()).andExpect(header().exists("Location"))
            .andExpect(jsonPath("$.orderStatus").value("OUT_FOR_DELIVERY"));
        mvc.perform(post(base + "/dispatch").with(actor(ownerId, "ADMIN"))).andExpect(status().isConflict());
        service.start(trip, driverId, false);
        mvc.perform(get(base + "/attempts").with(actor(otherDriverId, "DELIVERY_STAFF"))).andExpect(status().isForbidden());
        mvc.perform(post(base + "/attempts").with(actor(driverId, "DELIVERY_STAFF"))
            .contentType("application/json").content("{\"outcome\":\"FAILED\"}")).andExpect(status().isBadRequest());
        mvc.perform(post(base + "/attempts").with(actor(otherDriverId, "DELIVERY_STAFF"))
            .contentType("application/json").content("{\"outcome\":\"FAILED\",\"failureReason\":\"Absent\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(post(base + "/attempts").with(actor(driverId, "DELIVERY_STAFF"))
            .contentType("application/json").content("{\"outcome\":\"FAILED\",\"failureReason\":\"Absent\"}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.attemptedAt").isNotEmpty());
        mvc.perform(post(base + "/attempts").with(actor(driverId, "DELIVERY_STAFF"))
            .contentType("application/json").content("{\"outcome\":\"SUCCESS\",\"recipientName\":\"Customer\"}"))
            .andExpect(status().isConflict());
        mvc.perform(get(base + "/attempts").with(actor(driverId, "DELIVERY_STAFF")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].outcome").value("FAILED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements WHERE reference_type='ORDER' AND reference_id=? AND movement_type='RETURN'", Integer.class, orderId)).isZero();
        long attempt = assignmentService.attempts(assignment, driverId, false).getFirst().id();
        service.settle(trip, new SettleTripRequest(BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, null), ownerId, true);
        var pending = returns.pending().stream().filter(p -> p.orderId() == orderId).findFirst().orElseThrow();
        String body = "{\"lines\":[{\"loadItemId\":" + pending.lines().getFirst().loadItemId() + ",\"sellable\":2}]}";
        String inspection = "/api/v1/delivery/attempts/" + attempt + "/return-inspection";
        mvc.perform(post(inspection).with(actor(driverId, "DELIVERY_STAFF")).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(post(inspection).with(actor(ownerId, "SALES_STAFF")).contentType("application/json").content(body)).andExpect(status().isCreated());
        mvc.perform(post(inspection).with(actor(ownerId, "ADMIN")).contentType("application/json").content(body)).andExpect(status().isConflict());
        long nextTrip = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        long next = service.addOrder(nextTrip, new AddOrderRequest(orderId, true), ownerId, true).orders().getFirst().id();
        assertThat(next).isNotEqualTo(assignment);
        mvc.perform(post("/api/v1/delivery/assignments/" + next + "/dispatch").with(actor(ownerId, "ADMIN"))).andExpect(status().isCreated());
        service.start(nextTrip, driverId, false);
        mvc.perform(post("/api/v1/delivery/assignments/" + next + "/attempts").with(actor(driverId, "DELIVERY_STAFF"))
            .contentType("application/json").content("{\"outcome\":\"SUCCESS\",\"recipientName\":\"Customer\"}"))
            .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id=?", String.class, orderId)).isEqualTo("DELIVERED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_dispatches WHERE order_id=?", Integer.class, orderId)).isEqualTo(2);
        assertThat(assignmentService.attempts(assignment, driverId, false).getFirst().outcome()).isEqualTo(Outcome.FAILED);
        assertThat(assignmentService.attempts(next, driverId, false)).hasSize(1);
        assertThat(assignmentService.attempts(next, driverId, false).getFirst().outcome()).isEqualTo(Outcome.SUCCESS);
        assertThat(bottleLedger.ledger(bottleIds[0]).balance().bottlesHeld()).isEqualTo(2);
        assertThat(bottleLedger.ledger(bottleIds[0]).entries()).hasSize(1);
        assertThat(deliveryBottles.view(assignment,driverId,false).given()).isFalse();
    }

    @Autowired com.aquaflow.inventory.application.InventoryReturnService returns;

    private long dispatch(long trip) {
        return service.dispatch(trip, ownerId, true).id();
    }

    private void startTrip(long trip, long driver) {
        dispatch(trip);
        service.start(trip, driver, false);
    }

    private long failedTrip() {
        long trip = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        service.addOrder(trip, new AddOrderRequest(orderId), ownerId, true);
        startTrip(trip, driverId);
        service.recordResult(trip, orderId, new DeliveryResultRequest(Outcome.FAILED, null, "Vắng nhà", null), driverId, false);
        return trip;
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void returnInspectionRestocksOnlySellableAndCannotBeRepeated() throws Exception {
        long trip = failedTrip();
        assertThat(returns.pending()).noneMatch(p -> p.orderId() == orderId);
        service.settle(trip, new SettleTripRequest(BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, null), ownerId, true);
        var pending = returns.pending().stream().filter(p -> p.orderId() == orderId).findFirst().orElseThrow();
        long line = pending.lines().getFirst().loadItemId();
        String body = "{\"orderId\":"+orderId+",\"lines\":[{\"loadItemId\":"+line+",\"sellable\":1}],\"note\":\"Vỡ một bình\"}";
        String base = "/api/v1/inventory/returns";
        mvc.perform(post(base).with(actor(ownerId, "SALES_STAFF")).contentType("application/json").content(body))
            .andExpect(status().isCreated()).andExpect(header().exists("Location"))
            .andExpect(jsonPath("$.lines[0].sellable").value(1));
        assertThat(jdbc.queryForObject("SELECT on_hand FROM inventory_balances WHERE batch_id=?", Integer.class, pending.lines().getFirst().batchId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT SUM(quantity) FROM inventory_movements WHERE reference_type='ORDER' AND reference_id=? AND movement_type='RETURN'", Integer.class, orderId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id=?", String.class, orderId)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT quantity_returned FROM delivery_load_items WHERE id=?", Integer.class, line)).isEqualTo(2);
        mvc.perform(post(base).with(actor(ownerId, "ADMIN")).contentType("application/json").content(body)).andExpect(status().isConflict());
        assertThat(service.availableOrders(true)).anyMatch(o -> o.id() == orderId && o.redeliveryEligible());
        assertThat(returns.pending()).noneMatch(p -> p.orderId() == orderId);
    }

    @Test
    void invalidInspectionsDoNotChangeStockAndReassignmentBlocksReturns() throws Exception {
        long trip = failedTrip();
        service.settle(trip, new SettleTripRequest(BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, null), ownerId, true);
        var pending = returns.pending().stream().filter(p -> p.orderId() == orderId).findFirst().orElseThrow();
        long line = pending.lines().getFirst().loadItemId();
        String base = "/api/v1/inventory/returns";
        for (String lines : List.of("[]", "[{\"loadItemId\":"+line+",\"sellable\":3}]",
            "[{\"loadItemId\":"+line+",\"sellable\":-1}]", "[{\"loadItemId\":"+line+",\"sellable\":0}]",
            "[{\"loadItemId\":"+line+",\"sellable\":2},{\"loadItemId\":"+line+",\"sellable\":2}]")) {
            mvc.perform(post(base).with(actor(ownerId, "ADMIN")).contentType("application/json")
                .content("{\"orderId\":"+orderId+",\"lines\":"+lines+"}")).andExpect(status().isBadRequest());
        }
        jdbc.update("UPDATE product_batches SET expires_on=? WHERE id=?", LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")), pending.lines().getFirst().batchId());
        mvc.perform(post(base).with(actor(ownerId, "ADMIN")).contentType("application/json")
            .content("{\"orderId\":"+orderId+",\"lines\":[{\"loadItemId\":"+line+",\"sellable\":2}]}")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inventory_returns WHERE order_id=?", Integer.class, orderId)).isZero();
        long retry = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        assertThatThrownBy(() -> service.addOrder(retry, new AddOrderRequest(orderId, true), ownerId, true))
                .isInstanceOf(ConflictException.class);
        service.cancel(retry, ownerId, true);
        assertThat(returns.pending()).anyMatch(p -> p.orderId() == orderId);
    }

    @Test
    void returnsResourcesEnforceAccessAndSupportHistory() throws Exception {
        String base = "/api/v1/inventory/returns";
        mvc.perform(get(base)).andExpect(status().isUnauthorized());
        mvc.perform(get(base).with(actor(driverId, "DELIVERY_STAFF"))).andExpect(status().isForbidden());
        mvc.perform(post(base).with(actor(driverId, "DELIVERY_STAFF")).contentType("application/json").content("{}"))
            .andExpect(status().isForbidden());
        mvc.perform(get(base+"/999999999").with(actor(ownerId, "ADMIN"))).andExpect(status().isNotFound());
        mvc.perform(get(base+"?size=101").with(actor(ownerId, "ADMIN"))).andExpect(status().isBadRequest());
        long trip=failedTrip();
        service.settle(trip, new SettleTripRequest(BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, null), ownerId, true);
        long line=returns.pending().stream().filter(p->p.orderId()==orderId).findFirst().orElseThrow().lines().getFirst().loadItemId();
        var result=returns.create(new com.aquaflow.inventory.api.ReturnDtos.Create(orderId,
            List.of(new com.aquaflow.inventory.api.ReturnDtos.LineInput(line,0)),"Hỏng toàn bộ"),ownerId);
        mvc.perform(get(base+"/"+result.id()).with(actor(ownerId,"SALES_STAFF")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].sellable").value(0));
        mvc.perform(get(base).with(actor(ownerId,"ADMIN"))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements WHERE reference_id=? AND reference_type='ORDER' AND movement_type='RETURN'",Integer.class,orderId)).isZero();
    }


    long ownerId;
    long driverId;
    long otherDriverId;
    long orderId;
    long productId;
    long batchId;
    long itemId;

    @BeforeEach
    void prepare() {
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO roles(code, name) VALUES ('ADMIN','Owner') ON CONFLICT (code) DO NOTHING");
        jdbc.update("INSERT INTO roles(code, name) VALUES ('DELIVERY_STAFF','Driver') ON CONFLICT (code) DO NOTHING");
        ownerId = user("ADMIN", id + "-owner@delivery.test");
        driverId = user("DELIVERY_STAFF", id + "-driver@delivery.test");
        otherDriverId = user("DELIVERY_STAFF", id + "-other@delivery.test");
        productId = jdbc.queryForObject("""
                INSERT INTO products(sku, name, unit, sale_price) VALUES (?, 'Test water', 'binh', 15000)
                RETURNING id
                """, Long.class, id);
        batchId = jdbc.queryForObject("""
                INSERT INTO product_batches(product_id, lot_code, expires_on)
                VALUES (?, ?, ?) RETURNING id
                """, Long.class, productId, id, LocalDate.now().plusDays(90));
        orderId = jdbc.queryForObject("""
                INSERT INTO orders(order_code, channel, fulfillment_type, status, created_by,
                                   recipient_name, delivery_address)
                VALUES (?, 'PHONE', 'DELIVERY', 'PREPARING', ?, 'Nguyen A', '1 Test St')
                RETURNING id
                """, Long.class, id, ownerId);
        itemId = jdbc.queryForObject("""
                INSERT INTO order_items(order_id, product_id, quantity, unit_price, line_total)
                VALUES (?, ?, 2, 15000, 30000) RETURNING id
                """, Long.class, orderId, productId);
        jdbc.update("""
                INSERT INTO inventory_balances(batch_id, on_hand, reserved) VALUES (?, 2, 2)
                """, batchId);
        jdbc.update("""
                INSERT INTO stock_reservations(order_item_id, batch_id, quantity_reserved)
                VALUES (?, ?, 2)
                """, itemId, batchId);
    }

    private long user(String role, String email) {
        return jdbc.queryForObject("""
                INSERT INTO users(role_id, full_name, email, password_hash)
                VALUES ((SELECT id FROM roles WHERE code = ?), 'Delivery test', ?, 'unused') RETURNING id
                """, Long.class, role, email);
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor actor(long id, String role) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(id);
        return authentication(new UsernamePasswordAuthenticationToken(new AuthUserDetails(user), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void concurrentTripsCannotClaimTheSameOrder() throws Exception {
        long firstTrip = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        long secondTrip = service.create(new CreateTripRequest(otherDriverId, null), ownerId, true).id();
        long productId = jdbc.queryForObject("SELECT product_id FROM order_items WHERE order_id = ?", Long.class, orderId);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var start = new java.util.concurrent.CountDownLatch(1);
            java.util.function.LongFunction<java.util.concurrent.Callable<Boolean>> attempt = trip -> () -> {
                start.await();
                try { service.addOrder(trip, new AddOrderRequest(orderId), ownerId, true); return true; }
                catch (ConflictException error) { return false; }
            };
            var first = pool.submit(attempt.apply(firstTrip));
            var second = pool.submit(attempt.apply(secondTrip));
            start.countDown();
            assertThat(List.of(first.get(15, java.util.concurrent.TimeUnit.SECONDS), second.get(15, java.util.concurrent.TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM delivery_assignments WHERE order_id = ? AND active", Long.class, orderId)).isEqualTo(1);
        } finally {
            jdbc.update("DELETE FROM audit_logs WHERE entity_type='DELIVERY_TRIP' AND entity_id IN (?, ?)", firstTrip, secondTrip);
            jdbc.update("DELETE FROM delivery_assignments WHERE trip_id IN (?, ?)", firstTrip, secondTrip);
            jdbc.update("DELETE FROM delivery_trips WHERE id IN (?, ?)", firstTrip, secondTrip);
            jdbc.update("DELETE FROM order_dispatch_items WHERE dispatch_id IN (SELECT id FROM order_dispatches WHERE order_id = ?)", orderId);
            jdbc.update("DELETE FROM order_dispatches WHERE order_id = ?", orderId);
            jdbc.update("DELETE FROM stock_reservations WHERE order_item_id IN (SELECT id FROM order_items WHERE order_id = ?)", orderId);
            jdbc.update("DELETE FROM order_items WHERE order_id = ?", orderId);
            jdbc.update("DELETE FROM orders WHERE id = ?", orderId);
            jdbc.update("DELETE FROM inventory_balances WHERE batch_id IN (SELECT id FROM product_batches WHERE product_id = ?)", productId);
            jdbc.update("DELETE FROM product_batches WHERE product_id = ?", productId);
            jdbc.update("DELETE FROM products WHERE id = ?", productId);
            jdbc.update("DELETE FROM users WHERE id IN (?, ?, ?)", ownerId, driverId, otherDriverId);
        }
    }

    @Test
    void restResourcesEnforceRolesAndExposeOnlyOwnDriverTrips() throws Exception {
        String base = "/api/v1/delivery/trips";
        long salesId = user("SALES_STAFF", UUID.randomUUID() + "-sales@delivery.test");
        mvc.perform(get(base)).andExpect(status().isUnauthorized());
        mvc.perform(post(base).with(actor(driverId, "DELIVERY_STAFF")).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(post(base).with(actor(salesId, "SALES_STAFF")).contentType("application/json").content("{}"))
                .andExpect(status().isCreated());
        mvc.perform(post(base).with(actor(ownerId, "ADMIN")).contentType("application/json").content("{}"))
                .andExpect(status().isCreated()).andExpect(header().exists("Location"));
        long trip = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        mvc.perform(get(base + "/" + trip).with(actor(otherDriverId, "DELIVERY_STAFF"))).andExpect(status().isForbidden());
        mvc.perform(get(base + "/" + trip).with(actor(salesId, "SALES_STAFF"))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/delivery/drivers").with(actor(driverId, "DELIVERY_STAFF"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/delivery/drivers").with(actor(ownerId, "ADMIN"))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/delivery/available-orders").with(actor(ownerId, "ADMIN"))).andExpect(status().isOk());
        mvc.perform(post(base + "/" + trip + "/orders").with(actor(ownerId, "ADMIN"))
                .contentType("application/json").content("{\"orderId\":" + orderId + "}"))
                .andExpect(status().isCreated()).andExpect(header().string("Location", base + "/" + trip + "/orders/" + orderId));
        mvc.perform(post(base + "/" + trip + "/dispatch").with(actor(driverId, "DELIVERY_STAFF")))
                .andExpect(status().isForbidden());
        mvc.perform(post(base + "/" + trip + "/dispatch").with(actor(ownerId, "ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.orders[0].orderStatus").value("OUT_FOR_DELIVERY"));
        mvc.perform(put(base + "/" + trip + "/departure").with(actor(driverId, "DELIVERY_STAFF")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        assertThatThrownBy(() -> service.cancel(trip, ownerId, true)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.removeOrder(trip, orderId, ownerId, true)).isInstanceOf(ConflictException.class);
        mvc.perform(post(base + "/" + trip + "/orders/" + orderId + "/attempts").with(actor(driverId, "DELIVERY_STAFF"))
                .contentType("application/json").content("{\"outcome\":\"FAILED\"}"))
                .andExpect(status().isBadRequest());
        var response = mvc.perform(post(base + "/" + trip + "/orders/" + orderId + "/attempts").with(actor(driverId, "DELIVERY_STAFF"))
                .contentType("application/json").content("{\"outcome\":\"SUCCESS\",\"recipientName\":\"Nguyen A\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse();
        mvc.perform(get(response.getHeader("Location")).with(actor(driverId, "DELIVERY_STAFF")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("SUCCESS"));
        mvc.perform(get(response.getHeader("Location")).with(actor(otherDriverId, "DELIVERY_STAFF"))).andExpect(status().isForbidden());
        mvc.perform(put(base + "/" + trip + "/settlement").with(actor(ownerId, "ADMIN"))
                .contentType("application/json").content("{\"cashReported\":-1,\"cashConfirmed\":0,\"bottlesExpected\":0,\"bottlesConfirmed\":0}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void ownerCanCompleteATripWithoutAssigningAStaffAccount() throws Exception {
        String base = "/api/v1/delivery/trips";
        var owner = actor(ownerId, "ADMIN");
        var trip = mvc.perform(post(base).with(owner).contentType("application/json").content("{}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.driverId").value(ownerId))
                .andReturn().getResponse().getHeader("Location");

        mvc.perform(post(base).with(owner).contentType("application/json").content("{}"))
                .andExpect(status().isConflict());
        mvc.perform(post(trip + "/orders").with(owner).contentType("application/json")
                        .content("{\"orderId\":" + orderId + "}"))
                .andExpect(status().isCreated());
        mvc.perform(post(trip + "/dispatch").with(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.orders[0].orderStatus").value("OUT_FOR_DELIVERY"));
        mvc.perform(put(trip + "/departure").with(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        mvc.perform(post(trip + "/orders/" + orderId + "/attempts").with(owner).contentType("application/json")
                        .content("{\"outcome\":\"SUCCESS\",\"recipientName\":\"Nguyen A\"}"))
                .andExpect(status().isCreated());
        mvc.perform(put(trip + "/settlement").with(owner).contentType("application/json")
                        .content("{\"cashReported\":0,\"cashConfirmed\":0,\"bottlesExpected\":0,\"bottlesConfirmed\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.orders[0].orderStatus").value("DELIVERED"));
    }

    @Test
    void confirmedOrderGoesStraightOntoATripAndReturnsToConfirmedWhenItLeavesTheTrip() {
        jdbc.update("UPDATE orders SET status = 'CONFIRMED' WHERE id = ?", orderId);
        assertThat(service.availableOrders(true)).anyMatch(o -> o.id() == orderId);

        long trip = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        service.addOrder(trip, new AddOrderRequest(orderId), ownerId, true);
        assertThat(orderStatus()).isEqualTo("PREPARING");

        service.removeOrder(trip, orderId, ownerId, true);
        assertThat(orderStatus()).isEqualTo("CONFIRMED");
        assertThat(service.availableOrders(true)).anyMatch(o -> o.id() == orderId);

        service.addOrder(trip, new AddOrderRequest(orderId), ownerId, true);
        service.cancel(trip, ownerId, true);
        assertThat(orderStatus()).isEqualTo("CONFIRMED");
        // Hàng vẫn được giữ cho đơn suốt lúc lên và rời chuyến.
        assertThat(jdbc.queryForObject("SELECT reserved FROM inventory_balances WHERE batch_id = ?", Integer.class, batchId))
                .isEqualTo(2);

        long replacement = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        service.addOrder(replacement, new AddOrderRequest(orderId), ownerId, true);
        dispatch(replacement);
        assertThat(orderStatus()).isEqualTo("OUT_FOR_DELIVERY");
    }

    private String orderStatus() {
        return jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId);
    }

    @Test
    void cancelledTripReleasesOrderWithoutChangingStockAndKeepsHistory() {
        long trip = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        service.addOrder(trip, new AddOrderRequest(orderId), ownerId, true);
        assertThat(service.availableOrders(true)).noneMatch(o -> o.id() == orderId);
        assertThat(service.cancel(trip, ownerId, true).orders()).hasSize(1);
        assertThat(service.availableOrders(true)).anyMatch(o -> o.id() == orderId);
        long replacement = service.create(new CreateTripRequest(otherDriverId, null), ownerId, true).id();
        assertThat(service.addOrder(replacement, new AddOrderRequest(orderId), ownerId, true).orders()).hasSize(1);
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void failedDeliveryCanMoveToNewTripAfterHandoverAndHistoryRemainsVisible() {
        long trip = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        service.addOrder(trip, new AddOrderRequest(orderId), ownerId, true);
        startTrip(trip, driverId);
        service.start(trip, driverId, false);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM delivery_load_items WHERE assignment_id IN (SELECT id FROM delivery_assignments WHERE trip_id = ?)", Long.class, trip)).isEqualTo(1);
        service.recordResult(trip, orderId, new DeliveryResultRequest(Outcome.FAILED, null, "Vắng nhà", null), driverId, false);
        service.settle(trip, new SettleTripRequest(BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, null), ownerId, true);
        assertThat(service.get(trip, ownerId, true).orders()).hasSize(1);
        assertThat(service.availableOrders(true)).noneMatch(o -> o.id() == orderId);
        var pending = returns.pending().stream().filter(p -> p.orderId() == orderId).findFirst().orElseThrow();
        returns.create(new com.aquaflow.inventory.api.ReturnDtos.Create(orderId,
                List.of(new com.aquaflow.inventory.api.ReturnDtos.LineInput(
                        pending.lines().getFirst().loadItemId(), 2)), null), ownerId);
        assertThat(service.availableOrders(true)).anyMatch(o -> o.id() == orderId && o.redeliveryEligible());
        long abandoned = service.create(new CreateTripRequest(otherDriverId, null), ownerId, true).id();
        service.addOrder(abandoned, new AddOrderRequest(orderId, true), ownerId, true);
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId)).isEqualTo("PREPARING");
        assertThat(jdbc.queryForObject("SELECT reserved FROM inventory_balances WHERE batch_id = ?", Integer.class, batchId)).isEqualTo(2);
        service.cancel(abandoned, ownerId, true);
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT reserved FROM inventory_balances WHERE batch_id = ?", Integer.class, batchId)).isZero();

        jdbc.update("UPDATE product_batches SET expires_on = ? WHERE id = ?", LocalDate.now().minusDays(1), batchId);
        long redeliveryBatch = jdbc.queryForObject("""
                INSERT INTO product_batches(product_id, lot_code, expires_on)
                VALUES (?, 'REDELIVERY-LOT', ?) RETURNING id
                """, Long.class, productId, LocalDate.now().plusDays(120));
        jdbc.update("INSERT INTO inventory_balances(batch_id, on_hand, reserved) VALUES (?, 2, 0)", redeliveryBatch);

        long replacement = service.create(new CreateTripRequest(otherDriverId, null), ownerId, true).id();
        service.addOrder(replacement, new AddOrderRequest(orderId, true), ownerId, true);
        assertThat(jdbc.queryForObject("SELECT cancelled_at FROM orders WHERE id = ?",
                java.time.OffsetDateTime.class, orderId)).isNull();
        startTrip(replacement, otherDriverId);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_dispatches WHERE order_id = ?", Integer.class, orderId))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT SUM(quantity_loaded) FROM delivery_load_items l
                JOIN delivery_assignments a ON a.id = l.assignment_id WHERE a.trip_id = ?
                """, Integer.class, replacement)).isEqualTo(2);

        var firstTripOrder = service.get(trip, ownerId, true).orders().getFirst();
        var redeliveryTripOrder = service.get(replacement, ownerId, true).orders().getFirst();
        assertThat(firstTripOrder.items()).hasSize(1);
        assertThat(firstTripOrder.items().getFirst().lotCode()).isNotEqualTo("REDELIVERY-LOT");
        assertThat(redeliveryTripOrder.items()).singleElement()
                .satisfies(line -> assertThat(line.lotCode()).isEqualTo("REDELIVERY-LOT"));

        service.recordResult(replacement, orderId, new DeliveryResultRequest(Outcome.SUCCESS, "Khách", null, null), otherDriverId, false);
        assertThat(service.get(trip, ownerId, true).orders().getFirst().latestAttempt().outcome()).isEqualTo(Outcome.FAILED);
        assertThat(service.availableOrders(true)).noneMatch(o -> o.id() == orderId);
    }

    @Test
    void incompleteTripAndUnexplainedHandoverMismatchAreRejected() {
        long trip = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        assertThatThrownBy(() -> service.start(trip, driverId, false)).isInstanceOf(ConflictException.class);
        service.addOrder(trip, new AddOrderRequest(orderId), ownerId, true);
        dispatch(trip);
        service.start(trip, driverId, false);
        assertThatThrownBy(() -> service.cancel(trip, ownerId, true)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.settle(trip, new SettleTripRequest(BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, null), ownerId, true))
                .isInstanceOf(ConflictException.class);
        service.recordResult(trip, orderId, new DeliveryResultRequest(Outcome.SUCCESS, "Khách", null, null), driverId, false);
        assertThatThrownBy(() -> service.settle(trip, new SettleTripRequest(BigDecimal.TEN, BigDecimal.ZERO, 0, 0, null), ownerId, true))
                .isInstanceOf(com.aquaflow.shared.api.BadRequestException.class);
    }

    @Test
    void deliveryFlowDoesNotDoubleDispatchOrMarkPayment() {
        long tripId = service.create(new CreateTripRequest(null, "59A-12345"), ownerId, true).id();
        service.assignDriver(tripId, new AssignDriverRequest(driverId), ownerId, true);
        service.addOrder(tripId, new AddOrderRequest(orderId), ownerId, true);
        assertThatThrownBy(() -> service.recordResult(tripId, orderId,
                new DeliveryResultRequest(Outcome.SUCCESS, "Nguoi nhan", null, null), driverId, false))
                .isInstanceOf(ConflictException.class);

        dispatch(tripId);
        var started = service.start(tripId, driverId, false);
        assertThat(started.status()).isEqualTo("IN_PROGRESS");
        assertThat(jdbc.queryForObject("SELECT SUM(quantity_loaded) FROM delivery_load_items WHERE assignment_id = ?",
                Long.class, started.orders().getFirst().id())).isEqualTo(2L);

        service.recordResult(tripId, orderId,
                new DeliveryResultRequest(Outcome.SUCCESS, "Nguoi nhan", null, "Giao lai thanh cong"), driverId, false);
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId))
                .isEqualTo("DELIVERED");
        assertThat(jdbc.queryForObject("SELECT payment_status FROM orders WHERE id = ?", String.class, orderId))
                .isEqualTo("UNPAID");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements WHERE reference_type = 'ORDER' AND reference_id = ? AND movement_type = 'DISPATCH'",
                Long.class, orderId)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements WHERE reference_type = 'ORDER' AND reference_id = ? AND movement_type = 'RETURN'",
                Long.class, orderId)).isZero();

        var completed = service.settle(tripId,
                new SettleTripRequest(BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, "Da doi soat"), ownerId, true);
        assertThat(completed.status()).isEqualTo("COMPLETED");
        assertThat(completed.settlement()).isNotNull();
        assertThatThrownBy(() -> service.settle(tripId,
                new SettleTripRequest(BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, null), ownerId, true))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void tripDispatchKeepsEarlierAssignmentWhenLaterAssignmentCannotReserveStock() {
        long secondOrder = jdbc.queryForObject("""
                INSERT INTO orders(order_code, channel, fulfillment_type, status, created_by,
                                   recipient_name, delivery_address)
                VALUES (?, 'PHONE', 'DELIVERY', 'PREPARING', ?, 'Nguyen B', '2 Test St')
                RETURNING id
                """, Long.class, UUID.randomUUID().toString(), ownerId);
        jdbc.update("""
                INSERT INTO order_items(order_id, product_id, quantity, unit_price, line_total)
                VALUES (?, ?, 1, 15000, 15000)
                """, secondOrder, productId);
        long trip = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        service.addOrder(trip, new AddOrderRequest(orderId), ownerId, true);
        service.addOrder(trip, new AddOrderRequest(secondOrder), ownerId, true);

        assertThatThrownBy(() -> service.dispatch(trip, ownerId, true)).isInstanceOf(ConflictException.class);
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId)).isEqualTo("OUT_FOR_DELIVERY");
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, secondOrder)).isEqualTo("PREPARING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_dispatches WHERE order_id = ?",
                Integer.class, orderId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_dispatches WHERE order_id = ?",
                Integer.class, secondOrder)).isZero();
        assertThat(jdbc.queryForObject("SELECT on_hand FROM inventory_balances WHERE batch_id = ?", Integer.class, batchId)).isZero();
        assertThat(jdbc.queryForObject("SELECT reserved FROM inventory_balances WHERE batch_id = ?", Integer.class, batchId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements WHERE reference_type='ORDER' AND reference_id=?",
                Integer.class, orderId)).isEqualTo(1);
    }

    @Test
    void redeliveryRequiresInspectedReturnAndAvailableStockAndRollsBackOnShortage() {
        long trip = failedTrip();
        service.settle(trip, new SettleTripRequest(BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, null), ownerId, true);
        var pending = returns.pending().stream().filter(p -> p.orderId() == orderId).findFirst().orElseThrow();
        returns.create(new com.aquaflow.inventory.api.ReturnDtos.Create(orderId,
                List.of(new com.aquaflow.inventory.api.ReturnDtos.LineInput(
                        pending.lines().getFirst().loadItemId(), 0)), "Hàng hỏng"), ownerId);

        long retry = service.create(new CreateTripRequest(otherDriverId, null), ownerId, true).id();
        assertThatThrownBy(() -> service.addOrder(retry, new AddOrderRequest(orderId, true), ownerId, true))
                .isInstanceOf(ConflictException.class);
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM delivery_assignments WHERE order_id = ? AND active", Integer.class, orderId))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_dispatches WHERE order_id = ?", Integer.class, orderId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT on_hand FROM inventory_balances WHERE batch_id = ?", Integer.class, batchId)).isZero();
    }

    @Test
    void driversCannotViewOthersTripsAndOrderCannotBeOnTwoTrips() {
        long tripId = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        service.addOrder(tripId, new AddOrderRequest(orderId), ownerId, true);
        assertThatThrownBy(() -> service.get(tripId, otherDriverId, false))
                .isInstanceOf(AccessDeniedException.class);
        long otherTrip = service.create(new CreateTripRequest(otherDriverId, null), ownerId, true).id();
        assertThatThrownBy(() -> service.addOrder(otherTrip, new AddOrderRequest(orderId), ownerId, true))
                .isInstanceOf(ConflictException.class);
        service.removeOrder(tripId, orderId, ownerId, true);
        assertThat(service.addOrder(otherTrip, new AddOrderRequest(orderId), ownerId, true).orders())
                .hasSize(1);
    }

    @Test void driverCollectionsAreScopedIdempotentAndUpdatePaymentStatus() throws Exception {
        long trip = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        service.addOrder(trip, new AddOrderRequest(orderId), ownerId, true);
        dispatch(trip);
        service.start(trip, driverId, false);
        jdbc.update("UPDATE orders SET subtotal=30000 WHERE id=?", orderId);
        String path = "/api/v1/delivery/trips/"+trip+"/orders/"+orderId+"/collections";
        String body = "{\"requestId\":\""+UUID.randomUUID()+"\",\"amount\":10000,\"method\":\"CASH\",\"bottlesReturned\":0}";
        mvc.perform(post(path).with(actor(otherDriverId,"DELIVERY_STAFF")).contentType("application/json").content(body)).andExpect(status().isForbidden());
        for (int i=0; i<2; i++) mvc.perform(post(path).with(actor(driverId,"DELIVERY_STAFF")).contentType("application/json").content(body))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.balances[0].due").value(20000)).andExpect(jsonPath("$.cashExpected").value(10000));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payments WHERE order_id=?",Integer.class,orderId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT payment_status FROM orders WHERE id=?",String.class,orderId)).isEqualTo("PARTIALLY_PAID");
        mvc.perform(post(path).with(actor(driverId,"DELIVERY_STAFF")).contentType("application/json").content(body.replace("10000","30000")))
            .andExpect(status().isConflict());
        service.recordResult(trip,orderId,new DeliveryResultRequest(Outcome.SUCCESS,"Recipient",null,null),driverId,false);
        service.collect(trip,orderId,new CollectionRequest(UUID.randomUUID(),new BigDecimal("20000"),"BANK_TRANSFER",0),driverId,false);
        assertThat(jdbc.queryForObject("SELECT payment_status FROM orders WHERE id=?",String.class,orderId)).isEqualTo("PAID");
        assertThat(service.collections(trip,driverId,false).cashExpected()).isEqualByComparingTo("10000");
        service.settle(trip,new SettleTripRequest(new BigDecimal("10000"),new BigDecimal("10000"),0,0,null),ownerId,true);
    }

    @Test void salesCanCreateAssignAndSettleButDriversCannotManageTrips() throws Exception {
        String base = "/api/v1/delivery/trips";
        mvc.perform(get("/api/v1/delivery/drivers").with(actor(ownerId,"SALES_STAFF"))).andExpect(status().isOk());
        long trip = service.create(new CreateTripRequest(driverId,null),ownerId,true).id();
        mvc.perform(post(base+"/"+trip+"/orders").with(actor(ownerId,"SALES_STAFF")).contentType("application/json")
            .content("{\"orderId\":"+orderId+"}")).andExpect(status().isCreated());
        mvc.perform(put(base+"/"+trip+"/driver").with(actor(driverId,"DELIVERY_STAFF")).contentType("application/json")
            .content("{\"driverId\":"+otherDriverId+"}")).andExpect(status().isForbidden());
        mvc.perform(post(base+"/"+trip+"/dispatch").with(actor(ownerId,"SALES_STAFF")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.orders[0].orderStatus").value("OUT_FOR_DELIVERY"));
        mvc.perform(put(base+"/"+trip+"/departure").with(actor(ownerId,"SALES_STAFF"))).andExpect(status().isOk());
        service.recordResult(trip,orderId,new DeliveryResultRequest(Outcome.SUCCESS,"Recipient",null,null),driverId,false);
        mvc.perform(put(base+"/"+trip+"/settlement").with(actor(ownerId,"SALES_STAFF")).contentType("application/json")
            .content("{\"cashReported\":0,\"cashConfirmed\":0,\"bottlesExpected\":0,\"bottlesConfirmed\":0}")).andExpect(status().isOk());
    }

    @Autowired com.aquaflow.customer.order.application.OrderService orders;

    private int activeAssignments(long trip) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM delivery_assignments WHERE trip_id = ? AND active", Integer.class, trip);
    }

    @Test
    void cancellingAPreparingOrderTakesItOffItsPendingTripSoTheTripCanStillLeave() {
        long trip = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        service.addOrder(trip, new AddOrderRequest(orderId), ownerId, true);

        orders.transitionStatus(orderId, com.aquaflow.customer.order.domain.OrderStatus.CANCELLED);

        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT reserved FROM inventory_balances WHERE batch_id = ?", Integer.class, batchId)).isZero();
        assertThat(activeAssignments(trip)).isZero();

        // Đơn khác trên cùng chuyến vẫn xuất kho và khởi hành bình thường.
        long other = jdbc.queryForObject("""
                INSERT INTO orders(order_code, channel, fulfillment_type, status, created_by, recipient_name, delivery_address)
                VALUES (?, 'PHONE', 'DELIVERY', 'PREPARING', ?, 'Nguyen B', '2 Test St') RETURNING id
                """, Long.class, UUID.randomUUID().toString(), ownerId);
        long otherItem = jdbc.queryForObject("""
                INSERT INTO order_items(order_id, product_id, quantity, unit_price, line_total)
                VALUES (?, ?, 2, 15000, 30000) RETURNING id
                """, Long.class, other, productId);
        jdbc.update("INSERT INTO stock_reservations(order_item_id, batch_id, quantity_reserved) VALUES (?, ?, 2)", otherItem, batchId);
        jdbc.update("UPDATE inventory_balances SET reserved = 2 WHERE batch_id = ?", batchId);
        service.addOrder(trip, new AddOrderRequest(other), ownerId, true);
        startTrip(trip, driverId);
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, other)).isEqualTo("OUT_FOR_DELIVERY");
    }

    private int[] stock() {
        return jdbc.queryForObject("SELECT on_hand, reserved FROM inventory_balances WHERE batch_id = ?",
                (rs, i) -> new int[]{rs.getInt(1), rs.getInt(2)}, batchId);
    }

    @Test
    void dispatchedOrderCanLeaveATripThatHasNotDepartedAndStockComesBack() {
        long trip = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        service.addOrder(trip, new AddOrderRequest(orderId), ownerId, true);
        int[] before = stock();
        dispatch(trip);
        assertThat(stock()).containsExactly(before[0] - 2, before[1] - 2);

        assertThat(service.removeOrder(trip, orderId, ownerId, true).orders()).isEmpty();

        assertThat(stock()).containsExactly(before);
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId)).isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_dispatches WHERE order_id = ?", Integer.class, orderId)).isZero();
        assertThat(jdbc.queryForList("SELECT movement_type FROM inventory_movements WHERE reference_type = 'ORDER' AND reference_id = ? ORDER BY id",
                String.class, orderId)).containsExactly("DISPATCH", "RETURN");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE order_id = ? AND action = 'undoForTrip'", Integer.class, orderId)).isEqualTo(1);

        // Xếp lại, xuất kho lại rồi hủy cả chuyến: vẫn về đúng số ban đầu và hủy được đơn.
        service.addOrder(trip, new AddOrderRequest(orderId), ownerId, true);
        dispatch(trip);
        assertThat(service.cancel(trip, ownerId, true).status()).isEqualTo("CANCELLED");
        assertThat(stock()).containsExactly(before);
        assertThat(service.availableOrders(true)).anyMatch(o -> o.id() == orderId);
        orders.transitionStatus(orderId, com.aquaflow.customer.order.domain.OrderStatus.CANCELLED);
        assertThat(stock()).containsExactly(before[0], before[1] - 2);
    }

    @Test
    void dispatchedRedeliveryLeavingATripKeepsTheFirstDispatchAndCanBeSentAgain() {
        inspectedFailure();
        int[] before = stock();
        long retry = service.create(new CreateTripRequest(otherDriverId, null), ownerId, true).id();
        service.addOrder(retry, new AddOrderRequest(orderId, true), ownerId, true);
        dispatch(retry);

        service.removeOrder(retry, orderId, ownerId, true);

        assertThat(stock()).containsExactly(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_dispatches WHERE order_id = ?", Integer.class, orderId)).isEqualTo(1);
        assertThat(service.availableOrders(true)).anyMatch(o -> o.id() == orderId && o.redeliveryEligible());
        service.addOrder(retry, new AddOrderRequest(orderId, true), ownerId, true);
        startTrip(retry, otherDriverId);
        assertThat(stock()).containsExactly(before[0] - 2, before[1]);
    }

    @Test
    void ordersCannotLeaveATripThatIsOnTheRoad() {
        long trip = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        service.addOrder(trip, new AddOrderRequest(orderId), ownerId, true);
        startTrip(trip, driverId);
        int[] before = stock();
        assertThatThrownBy(() -> service.removeOrder(trip, orderId, ownerId, true)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.cancel(trip, ownerId, true)).isInstanceOf(ConflictException.class);
        assertThat(stock()).containsExactly(before);
    }

    /** Đơn giao thất bại, chuyến đã đối soát, hàng hoàn đã kiểm nhận về kho. */
    private void inspectedFailure() {
        long trip = failedTrip();
        service.settle(trip, new SettleTripRequest(BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, null), ownerId, true);
        var pending = returns.pending().stream().filter(p -> p.orderId() == orderId).findFirst().orElseThrow();
        returns.create(new com.aquaflow.inventory.api.ReturnDtos.Create(orderId,
                List.of(new com.aquaflow.inventory.api.ReturnDtos.LineInput(
                        pending.lines().getFirst().loadItemId(), 2)), null), ownerId);
    }

    @Test
    void refusedOrderCanLeaveTheWaitingListForGood() throws Exception {
        String path = "/api/v1/delivery/available-orders/" + orderId;
        mvc.perform(delete(path).with(actor(ownerId, "ADMIN"))).andExpect(status().isConflict());
        inspectedFailure();
        assertThat(service.availableOrders(true)).anyMatch(o -> o.id() == orderId && o.redeliveryEligible());
        assertThat(orders.findById(orderId).orElseThrow().deliveryFailed()).isTrue();

        mvc.perform(delete(path).with(actor(driverId, "DELIVERY_STAFF"))).andExpect(status().isForbidden());
        mvc.perform(delete(path).with(actor(ownerId, "SALES_STAFF"))).andExpect(status().isNoContent());

        assertThat(service.availableOrders(true)).noneMatch(o -> o.id() == orderId);
        assertThat(orders.findById(orderId).orElseThrow()).satisfies(order -> {
            assertThat(order.status()).isEqualTo(com.aquaflow.customer.order.domain.OrderStatus.CANCELLED);
            assertThat(order.deliveryFailed()).isFalse();
        });
        assertThat(jdbc.queryForObject("SELECT on_hand - reserved FROM inventory_balances WHERE batch_id = ?", Integer.class, batchId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM delivery_attempts da JOIN delivery_assignments a ON a.id = da.assignment_id WHERE a.order_id = ?",
                Integer.class, orderId)).isEqualTo(1);
        mvc.perform(delete(path).with(actor(ownerId, "ADMIN"))).andExpect(status().isConflict());
        mvc.perform(delete("/api/v1/delivery/available-orders/999999999").with(actor(ownerId, "ADMIN"))).andExpect(status().isNotFound());
        long retry = service.create(new CreateTripRequest(otherDriverId, null), ownerId, true).id();
        assertThatThrownBy(() -> service.addOrder(retry, new AddOrderRequest(orderId, true), ownerId, true)).isInstanceOf(ConflictException.class);
    }

    @Test
    void redeliveryOnTheRoadIsNoLongerMarkedAsFailed() {
        inspectedFailure();
        long retry = service.create(new CreateTripRequest(otherDriverId, null), ownerId, true).id();
        service.addOrder(retry, new AddOrderRequest(orderId, true), ownerId, true);
        startTrip(retry, otherDriverId);
        assertThat(orders.findById(orderId).orElseThrow().deliveryFailed()).isFalse();
        // Lại thất bại thì cờ bật lại và vẫn giao lại được lần nữa.
        service.recordResult(retry, orderId, new DeliveryResultRequest(Outcome.FAILED, null, "Vắng nhà", null), otherDriverId, false);
        assertThat(orders.findById(orderId).orElseThrow().deliveryFailed()).isTrue();
    }

    @Test
    void cancellingAPreparedRedeliveryReleasesOnlyTheNewReservationAndLeavesTheTrip() {
        long trip = failedTrip();
        service.settle(trip, new SettleTripRequest(BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, null), ownerId, true);
        var pending = returns.pending().stream().filter(p -> p.orderId() == orderId).findFirst().orElseThrow();
        returns.create(new com.aquaflow.inventory.api.ReturnDtos.Create(orderId,
                List.of(new com.aquaflow.inventory.api.ReturnDtos.LineInput(
                        pending.lines().getFirst().loadItemId(), 2)), null), ownerId);
        long retry = service.create(new CreateTripRequest(otherDriverId, null), ownerId, true).id();
        service.addOrder(retry, new AddOrderRequest(orderId, true), ownerId, true);
        assertThat(jdbc.queryForObject("SELECT reserved FROM inventory_balances WHERE batch_id = ?", Integer.class, batchId)).isEqualTo(2);

        orders.transitionStatus(orderId, com.aquaflow.customer.order.domain.OrderStatus.CANCELLED);

        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT delivery_failed FROM orders WHERE id = ?", Boolean.class, orderId)).isTrue();
        assertThat(jdbc.queryForObject("SELECT reserved FROM inventory_balances WHERE batch_id = ?", Integer.class, batchId)).isZero();
        assertThat(jdbc.queryForObject("SELECT on_hand FROM inventory_balances WHERE batch_id = ?", Integer.class, batchId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_dispatches WHERE order_id = ?", Integer.class, orderId)).isEqualTo(1);
        assertThat(activeAssignments(retry)).isZero();
        // Vẫn giao lại được sau đó.
        service.addOrder(retry, new AddOrderRequest(orderId, true), ownerId, true);
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId)).isEqualTo("PREPARING");
    }

    @Test
    void bottleLedgerRowsWrittenByADeliveryCannotBeVoidedButManualRowsCan() {
        var ids = bottleCustomer();
        long trip = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        long assignment = service.addOrder(trip, new AddOrderRequest(orderId), ownerId, true).orders().getFirst().id();
        startTrip(trip, driverId);
        service.recordResult(trip, orderId, new DeliveryResultRequest(Outcome.SUCCESS, "Recipient", null, null), driverId, false);
        deliveryBottles.receive(assignment, driverId, false, bottleReturn(ids[1], 1));
        service.collect(trip, orderId, new CollectionRequest(UUID.randomUUID(), BigDecimal.ZERO, "CASH", 0, new BigDecimal("50000")), driverId, false);

        var entries = bottleLedger.ledger(ids[0]).entries();
        assertThat(entries).filteredOn(e -> List.of("GIVE", "RECEIVE", "COLLECT").contains(e.kind())).hasSize(3)
                .allMatch(com.aquaflow.bottle.BottleLedgerDtos.Entry::fromDelivery);
        for (var entry : entries) {
            assertThatThrownBy(() -> bottleLedger.voidEntry(ids[0], UUID.fromString(entry.id()), ownerId,
                    new com.aquaflow.bottle.BottleLedgerDtos.Void(UUID.randomUUID(), "Ghi nhầm")))
                    .isInstanceOf(ConflictException.class).hasMessageContaining("chuyến giao");
        }
        assertThat(bottleLedger.ledger(ids[0]).balance().bottlesHeld()).isEqualTo(1);
        assertThat(bottleLedger.ledger(ids[0]).balance().depositHeld()).isEqualByComparingTo("50000");

        // Dòng nhân viên ghi tay vẫn hủy được như trước.
        var manual = bottleLedger.create(ids[0], ownerId, true, new com.aquaflow.bottle.BottleLedgerDtos.Create(
                UUID.randomUUID(), "COLLECT", null, null, new BigDecimal("10000"), null));
        assertThat(manual.fromDelivery()).isFalse();
        bottleLedger.voidEntry(ids[0], UUID.fromString(manual.id()), ownerId,
                new com.aquaflow.bottle.BottleLedgerDtos.Void(UUID.randomUUID(), "Ghi nhầm"));
        assertThat(bottleLedger.ledger(ids[0]).balance().depositHeld()).isEqualByComparingTo("50000");
    }

    @Autowired com.aquaflow.auth.application.StaffAccountService staffAccounts;

    private com.aquaflow.auth.api.dto.StaffRequests.Update staffStatus(com.aquaflow.auth.domain.UserStatus status) {
        return new com.aquaflow.auth.api.dto.StaffRequests.Update("Delivery test", null, status);
    }

    @Test
    void driverOnAnUnsettledTripCannotBeDeactivatedUntilTheTripIsSettled() {
        long trip = failedTrip(); // chuyến đang giao, đơn đã có kết quả nhưng chưa chốt
        assertThatThrownBy(() -> staffAccounts.update(driverId, staffStatus(com.aquaflow.auth.domain.UserStatus.INACTIVE)))
                .isInstanceOf(ConflictException.class).hasMessageContaining("chuyến #" + trip);
        assertThat(jdbc.queryForObject("SELECT status FROM users WHERE id = ?", String.class, driverId)).isEqualTo("ACTIVE");
        // Sửa tên/số điện thoại mà không đổi trạng thái vẫn được.
        staffAccounts.update(driverId, staffStatus(com.aquaflow.auth.domain.UserStatus.ACTIVE));

        service.settle(trip, new SettleTripRequest(BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, null), ownerId, true);
        assertThat(staffAccounts.update(driverId, staffStatus(com.aquaflow.auth.domain.UserStatus.INACTIVE)).status())
                .isEqualTo("INACTIVE");
    }

    @Test
    void driverOfATripWaitingToLeaveCanBeDeactivatedOnceReplaced() {
        long trip = service.create(new CreateTripRequest(driverId, null), ownerId, true).id();
        assertThatThrownBy(() -> staffAccounts.update(driverId, staffStatus(com.aquaflow.auth.domain.UserStatus.INACTIVE)))
                .isInstanceOf(ConflictException.class);
        service.assignDriver(trip, new AssignDriverRequest(otherDriverId), ownerId, true);
        assertThat(staffAccounts.update(driverId, staffStatus(com.aquaflow.auth.domain.UserStatus.INACTIVE)).status())
                .isEqualTo("INACTIVE");
    }
}
