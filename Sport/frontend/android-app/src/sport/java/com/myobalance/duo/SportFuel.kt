package com.myobalance.duo

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.floor
import kotlin.math.roundToInt

data class Food(val name:String,val protein:Double,val carbs:Double,val fat:Double){
    val kcal get()=protein*4+carbs*4+fat*9
    fun valid()=name.isNotBlank()&&name.length<=40&&listOf(protein,carbs,fat).all{it.isFinite()&&it in 0.0..100.0}&&protein+carbs+fat<=100
}
data class MealPart(val meal:String,val food:Int,val grams:Double)
data class FoodEntry(val id:String,val food:Food,val grams:Double,val meal:String,val date:String){
    val kcal get()=food.kcal*grams/100
    val protein get()=food.protein*grams/100
    val carbs get()=food.carbs*grams/100
    val fat get()=food.fat*grams/100
    fun valid()=food.valid()&&grams.isFinite()&&grams in 1.0..2000.0&&meal in FuelRules.meals&&FuelRules.validDate(date)
}
data class FuelSettings(val age:Int=28,val sex:String="male",val height:Double=170.0,val weight:Double=62.0,val activity:Double=1.4,val goal:String="日常均衡",val manual:Int=0,val confirmed:Boolean=false,val special:Boolean=false)
data class CommonMeal(val id:String,val name:String,val entries:List<FoodEntry>)
data class FuelState(val settings:FuelSettings=FuelSettings(),val entries:List<FoodEntry> = emptyList(),val customFoods:List<Food> = emptyList(),
    val favorites:List<CommonMeal> = emptyList(),val scenario:String="家庭做饭",val distribution:String="均衡",
    val targets:Map<String,Int> = emptyMap(),val replacements:Map<String,FoodEntry> = emptyMap())
object FuelRules{
    val meals=listOf("早餐","午餐","晚餐","加餐")
    val scenarios=listOf("家庭做饭","上班族外卖","学生食堂","植物性饮食")
    val distributions=listOf("均衡","高碳","低碳")
    fun today()=LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()
    fun validDate(date:String)=runCatching{LocalDate.parse(date).toString()==date&&date<=today()}.getOrDefault(false)
    fun valid(s:FuelSettings)=s.age in 18..80&&s.height.isFinite()&&s.height in 120.0..230.0&&s.weight.isFinite()&&s.weight in 35.0..250.0&&s.sex in listOf("male","female")&&s.activity in listOf(1.2,1.4,1.6,1.8)&&s.goal in listOf("减脂","增肌","维持","日常均衡")&&s.manual in 0..6000&&(s.manual==0||s.manual>=1200)&&!s.special
    private fun roundTen(n:Double)=(floor(n/10+0.5)*10).toInt()
    fun maintenance(s:FuelSettings)=roundTen((10*s.weight+6.25*s.height-5*s.age+if(s.sex=="male")5 else -161)*s.activity)
    fun estimated(s:FuelSettings)=roundTen((maintenance(s)+when(s.goal){"减脂"->-200;"增肌"->150;else->0}).toDouble())
    fun target(s:FuelSettings)=if(s.confirmed&&valid(s)&&estimated(s)>=1200)if(s.manual>0)s.manual else estimated(s)else 0
    fun ratios(distribution:String)=when(distribution){"高碳"->listOf(.25,.55,.2);"低碳"->listOf(.25,.35,.4);else->listOf(.25,.45,.3)}
    fun reference(foods:List<Food>,parts:List<MealPart>,scenario:String,distribution:String,target:Int,date:String):List<FoodEntry>{
        val ratios=ratios(distribution)
        val adjusted=parts.map{p->p.copy(grams=p.grams*when(p.food){0,1,2,9,10,11->ratios[1]/.45;14,15->ratios[2]/.3;else->1.0})}
        val base=parts.sumOf{foods[it.food].kcal*it.grams/100};val total=adjusted.sumOf{foods[it.food].kcal*it.grams/100}
        val scale=(if(target>0)target.toDouble()else base)/total
        return adjusted.mapIndexed{i,p->FoodEntry("ref-$scenario-$distribution-$i",foods[p.food],maxOf(5.0,floor(p.grams*scale/5+0.5)*5),p.meal,date)}
    }
    fun replacementKey(date:String,scenario:String,distribution:String,target:Int,id:String)="$date|$scenario|$distribution|$target|$id"
}
