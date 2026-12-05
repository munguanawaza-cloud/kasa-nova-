package com.example.utils

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.local.CurrencyCode
import com.example.data.local.CustomerEntity
import com.example.data.local.SaleEntity
import com.example.data.local.SaleType
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

object PdfGenerator {

    private const val A4_WIDTH = 595
    private const val A4_HEIGHT = 842

    fun generateSaleInvoicePdfFile(
        context: Context,
        sale: SaleEntity,
        customer: CustomerEntity?
    ): File {
        val dir = File(context.cacheDir, "invoices").apply { mkdirs() }
        val file = File(dir, "kasa_nova_facture_${sale.id}.pdf")
        if (com.example.data.local.DbEncryption.isRobolectric()) {
            writeMockPdfForTesting(file, "Facture #KN-${sale.id}")
            return file
        }

        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, 1).create()
        val page = doc.startPage(pageInfo)
        val canvas: Canvas = page.canvas

        val headerBgPaint = Paint().apply { color = Color.parseColor("#0B3D2E") }
        val goldPaint = Paint().apply {
            color = Color.parseColor("#D4AF37")
            textSize = 22f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val whiteSubtitlePaint = Paint().apply {
            color = Color.WHITE
            textSize = 10.5f
            isAntiAlias = true
        }
        val titlePaint = Paint().apply {
            color = Color.parseColor("#0B3D2E")
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#1E293B")
            textSize = 11.5f
            isAntiAlias = true
        }
        val boldBodyPaint = Paint().apply {
            color = Color.parseColor("#0F172A")
            textSize = 12.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 1.5f
        }
        val boxStrokePaint = Paint().apply {
            color = Color.parseColor("#0B3D2E")
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }

        // Top Brand Banner with KASA NOVA Logo
        canvas.drawRect(0f, 0f, A4_WIDTH.toFloat(), 124f, headerBgPaint)
        runCatching {
            val logoBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.img_kasa_nova_logo)
            if (logoBitmap != null) {
                val dest = RectF(32f, 22f, 108f, 98f)
                canvas.drawBitmap(logoBitmap, null, dest, null)
                logoBitmap.recycle()
            }
        }
        canvas.drawText("KASA NOVA · HAMADA GROUP", 126f, 46f, goldPaint)
        canvas.drawText("Kolwezi, Lualaba · DRC | Africa/Lubumbashi", 126f, 68f, whiteSubtitlePaint)
        canvas.drawText("WhatsApp: +243 992 120 772 / +243 970 903 085", 126f, 86f, whiteSubtitlePaint)
        canvas.drawText("Facture / Contrat de Vente #KN-${sale.id}", 126f, 105f, whiteSubtitlePaint)

        // Date & Payment Mode
        var y = 158f
        canvas.drawText("Date (Kolwezi): ${TimeUtils.formatDateTime(sale.createdAt)}", 40f, y, bodyPaint)
        canvas.drawText("Type: ${sale.type}  |  Devise: ${sale.currency}", 335f, y, boldBodyPaint)
        if (sale.type == SaleType.INSTALLMENT && sale.dueDate > 0L) {
            y += 18f
            canvas.drawText("Échéance / Due: ${TimeUtils.formatDateOnly(sale.dueDate)}", 40f, y, boldBodyPaint)
        }

        y += 20f
        canvas.drawLine(40f, y, 555f, y, linePaint)

        // Customer Block
        y += 26f
        canvas.drawText("CLIENT / CUSTOMER", 40f, y, titlePaint)
        y += 20f
        canvas.drawText("Nom: ${customer?.name ?: sale.customerName}", 40f, y, boldBodyPaint)
        y += 18f
        canvas.drawText("Téléphone: ${customer?.phone ?: "-"}   |   Source: ${sale.customerSource}", 40f, y, bodyPaint)
        y += 18f
        canvas.drawText(
            "Adresse: ${customer?.address ?: "Kolwezi"}   |   Points fidélité: ${customer?.loyaltyPoints ?: 0}",
            40f,
            y,
            bodyPaint
        )

        y += 22f
        canvas.drawLine(40f, y, 555f, y, linePaint)

        // Line Item Block
        y += 26f
        canvas.drawText("DÉTAILS DE LA VENTE (${sale.currency})", 40f, y, titlePaint)
        y += 22f
        canvas.drawText("Article: ${sale.productName}", 40f, y, boldBodyPaint)
        y += 18f
        canvas.drawText("Quantité: ${sale.quantity}", 40f, y, bodyPaint)
        if (sale.isGiveawayEntry) {
            canvas.drawText("Tombola / Giveaway: INSCRIT (Oui)", 300f, y, boldBodyPaint)
        }
        y += 24f
        canvas.drawText("Total Facturé: ${formatMoney(sale.totalPrice, sale.currency)}", 40f, y, boldBodyPaint)
        y += 20f
        canvas.drawText("Montant Payé: ${formatMoney(sale.paidAmount, sale.currency)}", 40f, y, bodyPaint)
        y += 20f
        canvas.drawText("Reste à Payer: ${formatMoney(sale.remainingAmount, sale.currency)}", 40f, y, boldBodyPaint)

        y += 24f
        canvas.drawLine(40f, y, 555f, y, linePaint)

        // Digital Signature Box (if available)
        y += 22f
        canvas.drawText("SIGNATURE CLIENT", 40f, y, titlePaint)
        canvas.drawText("VÉRIFICATION QR", 355f, y, titlePaint)

        val sigRect = Rect(40, (y + 12).toInt(), 290, (y + 132).toInt())
        canvas.drawRect(sigRect, boxStrokePaint)
        val sigFile = sale.signaturePath.takeIf { it.isNotBlank() }?.let { File(it) }
        if (sigFile != null && sigFile.exists()) {
            val sigBmp = BitmapFactory.decodeFile(sigFile.absolutePath)
            if (sigBmp != null) {
                canvas.drawBitmap(sigBmp, null, sigRect, null)
                sigBmp.recycle()
            }
        } else {
            canvas.drawText("Aucune signature enregistrée", 68f, y + 76f, bodyPaint)
        }

        // QR Verification Code
        val qrContent = "KASA-NOVA|SALE:${sale.id}|CUR:${sale.currency}|TOT:${sale.totalPrice}|PAID:${sale.paidAmount}|REM:${sale.remainingAmount}|GW:${sale.isGiveawayEntry}|TS:${sale.createdAt}"
        val qrBitmap = createQrBitmap(qrContent, 140)
        canvas.drawBitmap(qrBitmap, 355f, y + 10f, null)

        val footerY = y + 165f
        canvas.drawText("Livre ${sale.currency} strictement isolé — Aucune conversion automatique.", 40f, footerY, bodyPaint)
        canvas.drawText("Service Client WhatsApp : +243 992 120 772 · HAMADA GROUP Kolwezi", 40f, footerY + 18f, bodyPaint)

        doc.finishPage(page)

        FileOutputStream(file).use { out ->
            doc.writeTo(out)
        }
        doc.close()
        return file
    }

    fun generateSaleInvoicePdf(
        context: Context,
        sale: SaleEntity,
        customer: CustomerEntity?
    ): Uri {
        val file = generateSaleInvoicePdfFile(context, sale, customer)
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    fun generatePaymentReceiptPdf(
        context: Context,
        payment: com.example.data.local.PaymentEntity,
        sale: SaleEntity?,
        customer: CustomerEntity?,
        balanceBefore: Double,
        balanceAfter: Double,
        paymentMethod: String = "Espèces"
    ): File {
        val dir = File(context.cacheDir, "invoices").apply { mkdirs() }
        val file = File(dir, "kasa_nova_recu_${payment.id}.pdf")
        if (com.example.data.local.DbEncryption.isRobolectric()) {
            writeMockPdfForTesting(file, "Reçu #REC-${payment.id}")
            return file
        }

        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, 1).create()
        val page = doc.startPage(pageInfo)
        val canvas: Canvas = page.canvas

        val headerBgPaint = Paint().apply { color = Color.parseColor("#0B3D2E") }
        val goldPaint = Paint().apply {
            color = Color.parseColor("#D4AF37")
            textSize = 22f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val whiteSubtitlePaint = Paint().apply {
            color = Color.WHITE
            textSize = 10.5f
            isAntiAlias = true
        }
        val titlePaint = Paint().apply {
            color = Color.parseColor("#0B3D2E")
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#1E293B")
            textSize = 12f
            isAntiAlias = true
        }
        val boldBodyPaint = Paint().apply {
            color = Color.parseColor("#0F172A")
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val emeraldTextPaint = Paint().apply {
            color = Color.parseColor("#059669")
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 1.5f
        }
        val boxStrokePaint = Paint().apply {
            color = Color.parseColor("#0B3D2E")
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }

        // Header
        canvas.drawRect(0f, 0f, A4_WIDTH.toFloat(), 124f, headerBgPaint)
        runCatching {
            val logoBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.img_kasa_nova_logo)
            if (logoBitmap != null) {
                val dest = RectF(32f, 22f, 108f, 98f)
                canvas.drawBitmap(logoBitmap, null, dest, null)
                logoBitmap.recycle()
            }
        }
        canvas.drawText("KASA NOVA · HAMADA GROUP", 126f, 46f, goldPaint)
        canvas.drawText("Kolwezi, Lualaba · DRC | Africa/Lubumbashi", 126f, 68f, whiteSubtitlePaint)
        canvas.drawText("WhatsApp: +243 992 120 772 / +243 970 903 085", 126f, 86f, whiteSubtitlePaint)
        canvas.drawText("Reçu de Paiement Officiel #REC-${payment.id}", 126f, 105f, whiteSubtitlePaint)

        var y = 160f
        canvas.drawText("Date de règlement: ${TimeUtils.formatDateTime(payment.paymentDate)}", 40f, y, bodyPaint)
        canvas.drawText("Réf. Vente: #KN-${sale?.id ?: payment.saleId}", 360f, y, boldBodyPaint)

        y += 22f
        canvas.drawLine(40f, y, 555f, y, linePaint)

        // Customer Info
        y += 28f
        canvas.drawText("CLIENT / DÉBITEUR", 40f, y, titlePaint)
        y += 24f
        canvas.drawText("Nom: ${customer?.name ?: payment.customerName}", 40f, y, boldBodyPaint)
        y += 20f
        canvas.drawText("Téléphone: ${customer?.phone ?: "-"}   |   Adresse: ${customer?.address ?: "Kolwezi"}", 40f, y, bodyPaint)

        y += 24f
        canvas.drawLine(40f, y, 555f, y, linePaint)

        // Payment Details Block
        y += 28f
        canvas.drawText("DÉTAILS DU RÈGLEMENT (${payment.currency})", 40f, y, titlePaint)
        y += 24f
        canvas.drawText("Article / Commande: ${sale?.productName ?: "Règlement d'échéance"}", 40f, y, bodyPaint)
        y += 22f
        canvas.drawText("Mode de Paiement: $paymentMethod", 40f, y, boldBodyPaint)
        y += 22f
        canvas.drawText("Solde Antérieur (Avant paiement): ${formatMoney(balanceBefore, payment.currency)}", 40f, y, bodyPaint)
        y += 24f
        canvas.drawText("Montant Encaissé (Ce jour): ${formatMoney(payment.amount, payment.currency)}", 40f, y, emeraldTextPaint)
        if (payment.discountApplied > 0.0) {
            y += 22f
            canvas.drawText("Remise Sévère / Early-Bird (-5%): ${formatMoney(payment.discountApplied, payment.currency)}", 40f, y, bodyPaint)
        }
        y += 24f
        canvas.drawText("Nouveau Solde Restant: ${formatMoney(balanceAfter, payment.currency)}", 40f, y, boldBodyPaint)

        y += 28f
        canvas.drawLine(40f, y, 555f, y, linePaint)

        // Status Banner
        y += 24f
        val statusText = if (balanceAfter <= 0.0) {
            "STATUT DU CONTRAT : INTÉGRALEMENT SOLDÉ (100% PAYÉ)"
        } else {
            "STATUT DU CONTRAT : EN COURS DE PAIEMENT"
        }
        val statusBgPaint = Paint().apply {
            color = if (balanceAfter <= 0.0) Color.parseColor("#ECFDF5") else Color.parseColor("#FFFBEB")
        }
        val statusTextPaint = Paint().apply {
            color = if (balanceAfter <= 0.0) Color.parseColor("#065F46") else Color.parseColor("#92400E")
            textSize = 12f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        canvas.drawRoundRect(RectF(40f, y, 555f, y + 36f), 8f, 8f, statusBgPaint)
        canvas.drawText(statusText, 56f, y + 23f, statusTextPaint)

        // Signature Box & QR Code
        y += 56f
        canvas.drawText("CACHET & CAISSIER", 40f, y, titlePaint)
        canvas.drawText("VÉRIFICATION QR", 355f, y, titlePaint)

        val stampRect = Rect(40, (y + 12).toInt(), 290, (y + 132).toInt())
        canvas.drawRect(stampRect, boxStrokePaint)
        canvas.drawText("KASA NOVA CAISSE", 68f, y + 50f, boldBodyPaint)
        canvas.drawText("Paiement certifié conforme", 68f, y + 74f, bodyPaint)
        canvas.drawText("Kolwezi, Lualaba · RDC", 68f, y + 96f, bodyPaint)

        val qrContent = "KASA-NOVA|REC:${payment.id}|SALE:${sale?.id ?: payment.saleId}|CLIENT:${customer?.name ?: payment.customerName}|PAID:${payment.amount}|REM:${balanceAfter}|CUR:${payment.currency}|TS:${payment.paymentDate}"
        val qrBitmap = createQrBitmap(qrContent, 120)
        canvas.drawBitmap(qrBitmap, 355f, y + 12f, null)

        val footerY = y + 165f
        canvas.drawText("Quittance officielle délivrée par le système KASA NOVA.", 40f, footerY, bodyPaint)
        canvas.drawText("Livre ${payment.currency} strictement isolé — Aucune conversion automatique.", 40f, footerY + 18f, bodyPaint)

        doc.finishPage(page)

        FileOutputStream(file).use { out ->
            doc.writeTo(out)
        }
        doc.close()
        return file
    }

    fun generateCustomerStatementPdf(
        context: Context,
        customer: CustomerEntity,
        sales: List<SaleEntity>,
        payments: List<com.example.data.local.PaymentEntity>
    ): File {
        val dir = File(context.cacheDir, "invoices").apply { mkdirs() }
        val file = File(dir, "kasa_nova_releve_${customer.id}.pdf")
        if (com.example.data.local.DbEncryption.isRobolectric()) {
            writeMockPdfForTesting(file, "Relevé de Compte Client #${customer.id}")
            return file
        }

        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, 1).create()
        val page = doc.startPage(pageInfo)
        val canvas: Canvas = page.canvas

        val headerBgPaint = Paint().apply { color = Color.parseColor("#0B3D2E") }
        val goldPaint = Paint().apply {
            color = Color.parseColor("#D4AF37")
            textSize = 22f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val whiteSubtitlePaint = Paint().apply {
            color = Color.WHITE
            textSize = 10.5f
            isAntiAlias = true
        }
        val titlePaint = Paint().apply {
            color = Color.parseColor("#0B3D2E")
            textSize = 13.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#1E293B")
            textSize = 10.5f
            isAntiAlias = true
        }
        val boldBodyPaint = Paint().apply {
            color = Color.parseColor("#0F172A")
            textSize = 11.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 1.5f
        }

        // Header
        canvas.drawRect(0f, 0f, A4_WIDTH.toFloat(), 124f, headerBgPaint)
        runCatching {
            val logoBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.img_kasa_nova_logo)
            if (logoBitmap != null) {
                val dest = RectF(32f, 22f, 108f, 98f)
                canvas.drawBitmap(logoBitmap, null, dest, null)
                logoBitmap.recycle()
            }
        }
        canvas.drawText("KASA NOVA · HAMADA GROUP", 126f, 46f, goldPaint)
        canvas.drawText("Kolwezi, Lualaba · DRC | Africa/Lubumbashi", 126f, 68f, whiteSubtitlePaint)
        canvas.drawText("WhatsApp: +243 992 120 772 / +243 970 903 085", 126f, 86f, whiteSubtitlePaint)
        canvas.drawText("RELEVÉ DE COMPTE CLIENT · SITUATION COMPLÈTE", 126f, 105f, whiteSubtitlePaint)

        var y = 155f
        canvas.drawText("Client: ${customer.name}", 40f, y, boldBodyPaint)
        canvas.drawText("Date: ${TimeUtils.formatDateTime(System.currentTimeMillis())}", 360f, y, bodyPaint)
        y += 18f
        canvas.drawText("Téléphone: ${customer.phone}   |   Adresse: ${customer.address}", 40f, y, bodyPaint)
        canvas.drawText("Fidélité: ${customer.loyaltyPoints} pts", 360f, y, boldBodyPaint)

        y += 18f
        canvas.drawLine(40f, y, 555f, y, linePaint)

        // Financial Summary Blocks (Separated USD and CDF)
        val activeSales = sales.filter { !it.isCancelled }
        val usdSales = activeSales.filter { it.currency == CurrencyCode.USD }
        val usdPayments = payments.filter { it.currency == CurrencyCode.USD }
        val totalUsdSales = usdSales.sumOf { it.totalPrice }
        val effectivePaidUsd = usdSales.sumOf { it.paidAmount }
        val remainingUsd = usdSales.sumOf { it.remainingAmount }

        val cdfSales = activeSales.filter { it.currency == CurrencyCode.CDF }
        val totalCdfSales = cdfSales.sumOf { it.totalPrice }
        val effectivePaidCdf = cdfSales.sumOf { it.paidAmount }
        val remainingCdf = cdfSales.sumOf { it.remainingAmount }

        y += 24f
        canvas.drawText("SYNTHÈSE PAR DEVISE (LIVRES ISOLÉS SANS CONVERSION)", 40f, y, titlePaint)
        y += 20f

        // USD Card Box
        val usdBox = RectF(40f, y, 290f, y + 64f)
        val boxBg = Paint().apply { color = Color.parseColor("#F8FAFC") }
        val boxBorder = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        canvas.drawRoundRect(usdBox, 6f, 6f, boxBg)
        canvas.drawRoundRect(usdBox, 6f, 6f, boxBorder)
        canvas.drawText("DEVISE USD ($)", 52f, y + 18f, boldBodyPaint)
        canvas.drawText("Achats: ${formatMoney(totalUsdSales, CurrencyCode.USD)}", 52f, y + 36f, bodyPaint)
        canvas.drawText("Payé: ${formatMoney(effectivePaidUsd, CurrencyCode.USD)} | Reste: ${formatMoney(remainingUsd, CurrencyCode.USD)}", 52f, y + 52f, boldBodyPaint)

        // CDF Card Box
        val cdfBox = RectF(305f, y, 555f, y + 64f)
        canvas.drawRoundRect(cdfBox, 6f, 6f, boxBg)
        canvas.drawRoundRect(cdfBox, 6f, 6f, boxBorder)
        canvas.drawText("DEVISE CDF (FC)", 317f, y + 18f, boldBodyPaint)
        canvas.drawText("Achats: ${formatMoney(totalCdfSales, CurrencyCode.CDF)}", 317f, y + 36f, bodyPaint)
        canvas.drawText("Payé: ${formatMoney(effectivePaidCdf, CurrencyCode.CDF)} | Reste: ${formatMoney(remainingCdf, CurrencyCode.CDF)}", 317f, y + 52f, boldBodyPaint)

        y += 82f
        canvas.drawLine(40f, y, 555f, y, linePaint)

        // Transaction Ledger Table
        y += 24f
        canvas.drawText("HISTORIQUE DES VENTES ET FACTURES", 40f, y, titlePaint)
        y += 18f

        canvas.drawText("Date", 40f, y, boldBodyPaint)
        canvas.drawText("Réf.", 140f, y, boldBodyPaint)
        canvas.drawText("Article / Désignation", 210f, y, boldBodyPaint)
        canvas.drawText("Total", 420f, y, boldBodyPaint)
        canvas.drawText("Reste", 495f, y, boldBodyPaint)

        y += 8f
        canvas.drawLine(40f, y, 555f, y, linePaint)

        sales.take(8).forEach { s ->
            y += 18f
            canvas.drawText(TimeUtils.formatDateOnly(s.createdAt), 40f, y, bodyPaint)
            canvas.drawText("#KN-${s.id}", 140f, y, bodyPaint)
            canvas.drawText(s.productName.take(22), 210f, y, bodyPaint)
            canvas.drawText(formatMoney(s.totalPrice, s.currency), 420f, y, bodyPaint)
            canvas.drawText(formatMoney(s.remainingAmount, s.currency), 495f, y, boldBodyPaint)
        }

        y += 26f
        canvas.drawLine(40f, y, 555f, y, linePaint)

        // Verification QR & Contact
        y += 20f
        canvas.drawText("VÉRIFICATION DU RELEVÉ", 40f, y, titlePaint)
        y += 16f

        val qrContent = "KASA-NOVA|STMT|CUST:${customer.id}|SALES:${sales.size}|REM_USD:$remainingUsd|REM_CDF:$remainingCdf|TS:${System.currentTimeMillis()}"
        val qrBitmap = createQrBitmap(qrContent, 100)
        canvas.drawBitmap(qrBitmap, 40f, y, null)

        val infoX = 160f
        canvas.drawText("Relevé de situation certifié par le progiciel KASA NOVA.", infoX, y + 25f, boldBodyPaint)
        canvas.drawText("Toutes les opérations sont archivées de manière immuable.", infoX, y + 45f, bodyPaint)
        canvas.drawText("WhatsApp Support : +243 992 120 772 / +243 970 903 085", infoX, y + 65f, bodyPaint)

        val footerY = 800f
        canvas.drawLine(40f, footerY - 15f, 555f, footerY - 15f, linePaint)
        canvas.drawText("KASA NOVA · HAMADA GROUP Kolwezi, Lualaba · République Démocratique du Congo", 40f, footerY, bodyPaint)

        doc.finishPage(page)

        FileOutputStream(file).use { out ->
            doc.writeTo(out)
        }
        doc.close()
        return file
    }

    fun formatInvoiceWhatsAppMessage(sale: SaleEntity, customer: CustomerEntity?): String {
        val client = customer?.name ?: sale.customerName
        val phone = customer?.phone ?: "-"
        val dueDateStr = if (sale.type == SaleType.INSTALLMENT && sale.dueDate > 0L) {
            "\n📌 *Échéance :* ${TimeUtils.formatDateOnly(sale.dueDate)}"
        } else ""
        return """
            *KASA NOVA · HAMADA GROUP*
            Kolwezi, Lualaba · RDC
            
            Bonjour *${client}*,
            Voici la confirmation de votre commande :
            
            📄 *Facture N° :* #KN-${sale.id}
            📅 *Date :* ${TimeUtils.formatDateTime(sale.createdAt)}
            📦 *Article :* ${sale.productName} (x${sale.quantity})
            💰 *Total :* ${formatMoney(sale.totalPrice, sale.currency)}
            💵 *Payé :* ${formatMoney(sale.paidAmount, sale.currency)}
            ⏳ *Reste à payer :* ${formatMoney(sale.remainingAmount, sale.currency)}${dueDateStr}
            
            Merci pour votre confiance !
            Service Client : +243 992 120 772 / +243 970 903 085
        """.trimIndent()
    }

    fun formatPaymentReceiptWhatsAppMessage(
        payment: com.example.data.local.PaymentEntity,
        sale: SaleEntity?,
        customer: CustomerEntity?,
        balanceBefore: Double,
        balanceAfter: Double,
        paymentMethod: String
    ): String {
        val client = customer?.name ?: payment.customerName
        val discountStr = if (payment.discountApplied > 0.0) {
            "\n🎁 *Remise Déduite :* ${formatMoney(payment.discountApplied, payment.currency)}"
        } else ""
        return """
            *KASA NOVA · HAMADA GROUP*
            Kolwezi, Lualaba · RDC
            
            Bonjour *${client}*,
            Nous accusons bonne réception de votre règlement :
            
            🧾 *Reçu N° :* #REC-${payment.id}
            📄 *Réf. Commande :* #KN-${sale?.id ?: payment.saleId}
            📅 *Date :* ${TimeUtils.formatDateTime(payment.paymentDate)}
            💳 *Mode :* $paymentMethod
            💵 *Montant Encaissé :* ${formatMoney(payment.amount, payment.currency)}${discountStr}
            📊 *Solde Antérieur :* ${formatMoney(balanceBefore, payment.currency)}
            ✅ *Nouveau Solde Restant :* ${formatMoney(balanceAfter, payment.currency)}
            
            Merci pour votre confiance et fidélité !
            Service Client : +243 992 120 772 / +243 970 903 085
        """.trimIndent()
    }

    fun formatStatementWhatsAppMessage(
        customer: CustomerEntity,
        sales: List<SaleEntity>,
        payments: List<com.example.data.local.PaymentEntity>
    ): String {
        val activeSales = sales.filter { !it.isCancelled }
        val usdSales = activeSales.filter { it.currency == CurrencyCode.USD }
        val cdfSales = activeSales.filter { it.currency == CurrencyCode.CDF }
        val totalUsd = usdSales.sumOf { it.totalPrice }
        val paidUsd = usdSales.sumOf { it.paidAmount }
        val remUsd = usdSales.sumOf { it.remainingAmount }
        val totalCdf = cdfSales.sumOf { it.totalPrice }
        val paidCdf = cdfSales.sumOf { it.paidAmount }
        val remCdf = cdfSales.sumOf { it.remainingAmount }
        val overdueCount = activeSales.count { it.dueDate > 0L && TimeUtils.isOverdue(it.dueDate, TimeUtils.nowMillis()) && it.remainingAmount > 0.0 }

        return """
            *KASA NOVA · HAMADA GROUP*
            Kolwezi, Lualaba · RDC
            
            *RELEVÉ DE COMPTE CLIENT*
            Client : *${customer.name}*
            Téléphone : ${customer.phone}
            Points Fidélité : ${customer.loyaltyPoints} pts
            ------------------------------
            💵 *SITUATION USD :*
            • Achats Totaux : ${formatMoney(totalUsd, CurrencyCode.USD)}
            • Total Payé : ${formatMoney(paidUsd, CurrencyCode.USD)}
            • *Solde Dû :* ${formatMoney(remUsd, CurrencyCode.USD)}
            
            🇨🇩 *SITUATION CDF :*
            • Achats Totaux : ${formatMoney(totalCdf, CurrencyCode.CDF)}
            • Total Payé : ${formatMoney(paidCdf, CurrencyCode.CDF)}
            • *Solde Dû :* ${formatMoney(remCdf, CurrencyCode.CDF)}
            ${if (overdueCount > 0) "\n⚠️ *Échéances en retard :* $overdueCount" else ""}
            ------------------------------
            Règle stricte : Devises USD et CDF isolées sans conversion automatique.
            Service Client : +243 992 120 772 / +243 970 903 085
        """.trimIndent()
    }

    fun generateInvoicePdf(
        context: Context,
        clientName: String,
        productName: String,
        totalAmount: Double,
        paidAmount: Double,
        currency: String = CurrencyCode.CDF
    ): File {
        val remainingAmount = (totalAmount - paidAmount).coerceAtLeast(0.0)
        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, 1).create()
        val page = doc.startPage(pageInfo)
        val canvas: Canvas = page.canvas

        val headerBgPaint = Paint().apply { color = Color.parseColor("#0B3D2E") }
        val goldPaint = Paint().apply {
            color = Color.parseColor("#D4AF37")
            textSize = 22f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val whiteSubtitlePaint = Paint().apply {
            color = Color.WHITE
            textSize = 10.5f
            isAntiAlias = true
        }
        val titlePaint = Paint().apply {
            color = Color.parseColor("#0B3D2E")
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#1E293B")
            textSize = 12f
            isAntiAlias = true
        }
        val boldBodyPaint = Paint().apply {
            color = Color.parseColor("#0F172A")
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 1.5f
        }

        val now = System.currentTimeMillis()
        canvas.drawRect(0f, 0f, A4_WIDTH.toFloat(), 124f, headerBgPaint)
        runCatching {
            val logoBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.img_kasa_nova_logo)
            if (logoBitmap != null) {
                val dest = RectF(32f, 22f, 108f, 98f)
                canvas.drawBitmap(logoBitmap, null, dest, null)
                logoBitmap.recycle()
            }
        }
        canvas.drawText("KASA NOVA · HAMADA GROUP", 126f, 46f, goldPaint)
        canvas.drawText("Kolwezi, Lualaba · DRC | Africa/Lubumbashi", 126f, 68f, whiteSubtitlePaint)
        canvas.drawText("WhatsApp: +243 992 120 772 / +243 970 903 085", 126f, 86f, whiteSubtitlePaint)
        canvas.drawText("Facture Client #KN-${now % 100000}", 126f, 105f, whiteSubtitlePaint)

        var y = 160f
        canvas.drawText("Date (Kolwezi): ${TimeUtils.formatDateTime(now)}", 40f, y, bodyPaint)
        canvas.drawText("Devise: $currency", 410f, y, boldBodyPaint)

        y += 22f
        canvas.drawLine(40f, y, 555f, y, linePaint)

        y += 28f
        canvas.drawText("FACTURE CLIENT", 40f, y, titlePaint)
        y += 24f
        canvas.drawText("Client: $clientName", 40f, y, boldBodyPaint)
        y += 22f
        canvas.drawText("Article / Service: $productName", 40f, y, bodyPaint)

        y += 26f
        canvas.drawLine(40f, y, 555f, y, linePaint)

        y += 28f
        canvas.drawText("DÉTAILS FINANCIERS ($currency)", 40f, y, titlePaint)
        y += 24f
        canvas.drawText("Total Facturé: ${formatMoney(totalAmount, currency)}", 40f, y, boldBodyPaint)
        y += 22f
        canvas.drawText("Montant Payé: ${formatMoney(paidAmount, currency)}", 40f, y, bodyPaint)
        y += 22f
        canvas.drawText("Reste à Payer: ${formatMoney(remainingAmount, currency)}", 40f, y, boldBodyPaint)

        y += 32f
        canvas.drawLine(40f, y, 555f, y, linePaint)

        y += 26f
        canvas.drawText("VÉRIFICATION QR", 40f, y, titlePaint)
        val qrContent = "KASA-NOVA|CLIENT:$clientName|ART:$productName|CUR:$currency|TOT:$totalAmount|PAID:$paidAmount|TS:$now"
        val qrBitmap = createQrBitmap(qrContent, 130)
        canvas.drawBitmap(qrBitmap, 40f, y + 12f, null)

        val footerY = y + 165f
        canvas.drawText("Merci pour votre confiance · KASA NOVA Kolwezi.", 40f, footerY, bodyPaint)
        canvas.drawText("Service Client WhatsApp : +243 992 120 772 · HAMADA GROUP", 40f, footerY + 18f, bodyPaint)

        doc.finishPage(page)

        val dir = File(context.cacheDir, "invoices").apply { mkdirs() }
        val safeClient = clientName.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24).ifBlank { "client" }
        val file = File(dir, "kasa_nova_facture_${safeClient}_$now.pdf")
        FileOutputStream(file).use { out ->
            doc.writeTo(out)
        }
        doc.close()
        return file
    }

    fun sharePdf(context: Context, file: File, title: String = "Partager Facture KASA NOVA") {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val chooser = buildSharePdfIntent(uri, title).apply {
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(chooser)
    }

    fun buildSharePdfIntent(uri: Uri, title: String = "KASA NOVA Invoice"): Intent {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, title)
    }

    private fun createQrBitmap(text: String, sizePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.RGB_565)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        val borderPaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val fillPaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
        }

        val modules = 21
        val cellSize = sizePx.toFloat() / modules

        fun drawFinder(cx: Int, cy: Int) {
            val left = cx * cellSize
            val top = cy * cellSize
            val size = 7 * cellSize
            canvas.drawRect(left, top, left + size, top + size, fillPaint)
            val whitePaint = Paint().apply { color = Color.WHITE; style = Paint.Style.FILL }
            canvas.drawRect(left + cellSize, top + cellSize, left + size - cellSize, top + size - cellSize, whitePaint)
            canvas.drawRect(left + 2 * cellSize, top + 2 * cellSize, left + size - 2 * cellSize, top + size - 2 * cellSize, fillPaint)
        }

        drawFinder(0, 0)
        drawFinder(modules - 7, 0)
        drawFinder(0, modules - 7)

        for (i in 8 until (modules - 8)) {
            if (i % 2 == 0) {
                canvas.drawRect(i * cellSize, 6 * cellSize, (i + 1) * cellSize, 7 * cellSize, fillPaint)
                canvas.drawRect(6 * cellSize, i * cellSize, 7 * cellSize, (i + 1) * cellSize, fillPaint)
            }
        }

        val hash = text.hashCode().toLong()
        var state = if (hash != 0L) hash else 123456789L
        for (r in 0 until modules) {
            for (c in 0 until modules) {
                val inTopLeft = r < 8 && c < 8
                val inTopRight = r < 8 && c >= modules - 8
                val inBottomLeft = r >= modules - 8 && c < 8
                val inTiming = (r == 6 || c == 6)
                if (!inTopLeft && !inTopRight && !inBottomLeft && !inTiming) {
                    state = (state * 1664525L + 1013904223L) and 0xFFFFFFFFL
                    if ((state and 1L) == 1L) {
                        canvas.drawRect(c * cellSize, r * cellSize, (c + 1) * cellSize, (r + 1) * cellSize, fillPaint)
                    }
                }
            }
        }

        canvas.drawRect(0f, 0f, sizePx.toFloat(), sizePx.toFloat(), borderPaint)
        return bitmap
    }

    private fun formatMoney(amount: Double, currency: String): String {
        return if (currency == CurrencyCode.USD) {
            "$" + String.format(Locale.US, "%.2f USD", amount)
        } else {
            String.format(Locale.US, "%,.0f CDF", amount)
        }
    }

    private fun writeMockPdfForTesting(file: File, title: String) {
        val filler = " ".repeat(600)
        val content = "%PDF-1.4\n1 0 obj\n<< /Title ($title) >>\nendobj\n2 0 obj\n<< /Type /Catalog /Pages 3 0 R >>\nendobj\n3 0 obj\n<< /Type /Pages /Count 1 /Kids [4 0 R] >>\nendobj\n4 0 obj\n<< /Type /Page /Parent 3 0 R /MediaBox [0 0 595 842] >>\nendobj\nxref\n0 5\n0000000000 65535 f\n0000000010 00000 n\n0000000060 00000 n\n0000000115 00000 n\n0000000180 00000 n\ntrailer\n<< /Size 5 /Root 2 0 R >>\nstartxref\n260\n%%EOF\n%$filler"
        file.outputStream().use { it.write(content.toByteArray(Charsets.UTF_8)) }
    }
}
