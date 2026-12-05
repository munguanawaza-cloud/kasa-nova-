# KASA NOVA — Room Schema Backup (Version 6)

Snapshot taken prior to non-destructive upgrade to Room v7.

Tables preserved:
- `customers` (`id`, `name`, `phone`, `address`, `gps_lat`, `gps_lng`, `source`, `status`, `loyalty_points`, `is_synced`, `updated_at`)
- `products` (`id`, `name`, `category`, `cost_usd`, `cost_cdf`, `price_usd`, `price_cdf`, `stock_quantity`, `video_url`, `is_synced`, `updated_at`)
- `sales` (`id`, `customer_id`, `product_id`, `customer_name`, `product_name`, `customer_source`, `type`, `quantity`, `total_price`, `profit_amount`, `currency`, `paid_amount`, `remaining_amount`, `due_date`, `signature_path`, `is_giveaway_entry`, `created_at`, `day_key`, `is_synced`)
- `payments` (`id`, `sale_id`, `customer_name`, `amount`, `discount_applied`, `currency`, `payment_date`, `day_key`, `is_synced`)
- `expenses` (`id`, `title`, `amount`, `currency`, `expense_date`, `day_key`, `is_synced`)
- `chat_messages` (`id`, `remote_id`, `sender_role`, `sender_name`, `text`, `created_at`, `is_synced`)
- `transactions` (`id`, `type`, `amount`, `currency`, `paymentChannel`, `customerName`, `costOfGoods`, `description`, `timestamp`, `syncStatus`)
- `work_shifts` (`id`, `date_key`, `user_name`, `role`, `check_in_millis`, `check_out_millis`, `zone`, `is_synced`)
- `cash_reconciliations` (`id`, `date_key`, `user_name`, `expected_usd`, `actual_usd`, `expected_cdf`, `actual_cdf`, `difference_usd`, `difference_cdf`, `status`, `note`, `created_at`, `is_synced`)
