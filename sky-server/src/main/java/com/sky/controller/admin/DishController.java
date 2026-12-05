package com.sky.controller.admin;


import com.sky.dto.DishDTO;
import com.sky.dto.DishPageQueryDTO;
import com.sky.entity.Dish;
import com.sky.result.PageResult;
import com.sky.result.Result;
import com.sky.service.DishService;
import com.sky.vo.DishVO;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/admin/dish")
@Api(tags = "菜品相关接口")
@Slf4j
public class DishController {
    @Autowired
    private DishService dishService;
    @Autowired
    private RedisTemplate redisTemplate;
    @PostMapping
    @ApiOperation("新增菜品")
    public Result save(@RequestBody DishDTO dishDTO){
        log.info("新增菜品：{}", dishDTO);
        dishService.saveWithFlavor(dishDTO);

        deleteDishCache(dishDTO.getCategoryId());
        return Result.success();
    }

    /**
     * 分页查询菜品
     */
    @GetMapping("/page")
    @ApiOperation("分页查询菜品")
    public Result<PageResult> page(DishPageQueryDTO dishPageQueryDTO){
        log.info("菜品分页查询：{}", dishPageQueryDTO);
        PageResult pageResult = dishService.pageQuery(dishPageQueryDTO);
        return Result.success(pageResult);
    }

    /**
     * 菜品批量删除
     */
    @DeleteMapping
    @ApiOperation("菜品批量删除")
    public Result delete(@RequestParam List<Long> ids){
        log.info("菜品批量删除：{}", ids);
        Set<Long> categoryIds = new HashSet<Long>();
        for (Long id : ids) {
            DishVO dishVO = dishService.getByIdWithFlavor(id);
            if (dishVO != null && dishVO.getCategoryId() != null) {
                categoryIds.add(dishVO.getCategoryId());
            }
        }
        dishService.deleteBatch(ids);
        for (Long categoryId : categoryIds) {
            deleteDishCache(categoryId);
        }
        return Result.success();
    }

    @GetMapping("/{id}")
    @ApiOperation("根据id查询菜品")
    public Result<DishVO> getById(@PathVariable Long id){
        log.info("根据id查询菜品：{}", id);
        DishVO dishVO = dishService.getByIdWithFlavor(id);
        return Result.success(dishVO);
    }

    /**
     * 修改菜品
     */
    @PutMapping
    @ApiOperation("修改菜品")
    public Result update(@RequestBody DishDTO dishDTO){
        log.info("修改菜品：{}", dishDTO);
        DishVO oldDish = dishService.getByIdWithFlavor(dishDTO.getId());
        dishService.updateWithFlavor(dishDTO);
        if (oldDish != null) {
            deleteDishCache(oldDish.getCategoryId());
        }
        if (dishDTO.getCategoryId() != null
                && (oldDish == null || !dishDTO.getCategoryId().equals(oldDish.getCategoryId()))) {
            deleteDishCache(dishDTO.getCategoryId());
        }
        return Result.success();
    }

    /**
     * 根据分类id查询菜品
     * @param categoryId
     * @return
     */
    @GetMapping("/list")
    @ApiOperation("根据分类id查询菜品")
    public Result<List<Dish>> list(Long categoryId){
        List<Dish> list = dishService.list(categoryId);
        return Result.success(list);
    }

    /**
     * 菜品起售停售
     * @param status
     * @param id
     * @return
     */
    @PostMapping("/status/{status}")
    @ApiOperation("菜品起售停售")
    public Result<String> startOrStop(@PathVariable Integer status, Long id){
        DishVO dishVO = dishService.getByIdWithFlavor(id);
        dishService.startOrStop(status,id);
        if (dishVO != null) {
            deleteDishCache(dishVO.getCategoryId());
        }

        return Result.success();
    }

    private void deleteDishCache(Long categoryId) {
        if (categoryId == null) {
            return;
        }
        redisTemplate.delete("dish_" + categoryId);
    }
}

