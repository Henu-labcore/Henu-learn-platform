CREATE TABLE IF NOT EXISTS learning_exercise (
    item_pk BIGINT NOT NULL PRIMARY KEY,
    requirements TEXT NOT NULL,
    test_input TEXT NOT NULL,
    expected_output TEXT NOT NULL,
    CONSTRAINT fk_learning_exercise_item FOREIGN KEY (item_pk)
        REFERENCES learning_item (item_pk) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO learning_exercise (item_pk, requirements, test_input, expected_output)
SELECT item_pk, '从标准输入读取一个大写英文字母串，再读取一个整数位移量。对每个字母执行凯撒位移，超过 Z 时循环回 A。输出转换后的字符串。', CONCAT('XYZ', CHAR(10), '3'), 'ABC'
FROM learning_item WHERE json_id = 834729 AND title LIKE '凯撒密码%'
ON DUPLICATE KEY UPDATE learning_exercise.item_pk = learning_exercise.item_pk;

INSERT INTO learning_exercise (item_pk, requirements, test_input, expected_output)
SELECT item_pk, '从标准输入读取一个大写英文字母串，再读取同一行的整数 a 和 b。令 A 对应 0，按 (a*x+b) mod 26 转换每个字母，输出转换后的字符串。', CONCAT('ABC', CHAR(10), '5 8'), 'INS'
FROM learning_item WHERE json_id = 873492 AND title LIKE '仿射密码%'
ON DUPLICATE KEY UPDATE learning_exercise.item_pk = learning_exercise.item_pk;
