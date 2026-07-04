#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
遞迴列出目錄下所有檔案的腳本
輸出檔案層級、名稱和大小到 txt 檔案
"""

import os
from pathlib import Path
from datetime import datetime


def format_size(size_bytes):
    """將位元組大小格式化為可讀格式"""
    for unit in ['B', 'KB', 'MB', 'GB', 'TB']:
        if size_bytes < 1024.0:
            return f"{size_bytes:.2f} {unit}"
        size_bytes /= 1024.0
    return f"{size_bytes:.2f} PB"


def list_files_recursive(directory, output_file, base_level=0):
    """
    遞迴列出目錄中的所有檔案
    
    參數:
        directory: 要掃描的目錄路徑
        output_file: 輸出檔案物件
        base_level: 當前層級(用於縮排顯示)
    """
    try:
        # 獲取目錄中的所有項目並排序
        items = sorted(os.listdir(directory))
        
        for item in items:
            item_path = os.path.join(directory, item)
            
            try:
                # 計算縮排
                indent = "│   " * base_level + "├── "
                
                if os.path.isfile(item_path):
                    # 如果是檔案,獲取大小
                    size = os.path.getsize(item_path)
                    size_str = format_size(size)
                    
                    # 寫入檔案資訊
                    line = f"{indent}{item} ({size_str})\n"
                    output_file.write(line)
                    print(line.rstrip())  # 同時顯示在終端
                    
                elif os.path.isdir(item_path):
                    # 如果是目錄,標記並遞迴處理
                    line = f"{indent}{item}/\n"
                    output_file.write(line)
                    print(line.rstrip())
                    
                    # 遞迴處理子目錄
                    list_files_recursive(item_path, output_file, base_level + 1)
                    
            except PermissionError:
                error_line = f"{indent}{item} [權限被拒]\n"
                output_file.write(error_line)
                print(error_line.rstrip())
            except Exception as e:
                error_line = f"{indent}{item} [錯誤: {str(e)}]\n"
                output_file.write(error_line)
                print(error_line.rstrip())
                
    except PermissionError:
        error_msg = f"無法存取目錄: {directory}\n"
        output_file.write(error_msg)
        print(error_msg.rstrip())


def main():
    """主函數"""
    # 獲取當前目錄
    current_dir = os.getcwd()
    output_filename = "file_list.txt"
    
    print(f"開始掃描目錄: {current_dir}")
    print(f"輸出檔案: {output_filename}")
    print("-" * 60)
    
    # 開啟輸出檔案
    with open(output_filename, 'w', encoding='utf-8') as f:
        # 寫入標題
        scan_time = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        header = f"目錄結構列表\n"
        header += f"根目錄: {current_dir}\n"
        header += f"掃描時間: {scan_time}\n"
        header += "=" * 60 + "\n\n"
        f.write(header)
        print(header)
        
        # 寫入根目錄
        root_line = f"{os.path.basename(current_dir) or current_dir}/\n"
        f.write(root_line)
        print(root_line.rstrip())
        
        # 開始遞迴列出檔案
        list_files_recursive(current_dir, f, base_level=0)
        
        # 寫入結尾
        footer = "\n" + "=" * 60 + "\n掃描完成\n"
        f.write(footer)
        print(footer)
    
    print(f"\n檔案列表已儲存至: {output_filename}")


if __name__ == "__main__":
    main()