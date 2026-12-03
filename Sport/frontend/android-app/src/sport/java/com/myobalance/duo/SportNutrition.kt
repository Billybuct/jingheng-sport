package com.myobalance.duo

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlin.math.roundToInt

@Composable fun SportSelect(label:String,options:List<String>,value:String,choose:(String)->Unit){
    var expanded by remember{mutableStateOf(false)}
    Column{Copy(label);OutlinedButton(onClick={expanded=true},modifier=Modifier.fillMaxWidth()){Text("$value ▾")}
        DropdownMenu(expanded=expanded,onDismissRequest={expanded=false},modifier=Modifier.heightIn(max=320.dp)){options.forEach{option->DropdownMenuItem(text={Text(option)},onClick={choose(option);expanded=false})}}
    }
}
@Composable fun SportNutrition(s:SportState,model:SportModel,ask:()->Unit){
    val fuel=s.fuel
    var date by rememberSaveable{mutableStateOf(FuelRules.today())};var dateInput by rememberSaveable{mutableStateOf(date)}
    var settings by remember{mutableStateOf(false)};var settingsDraft by remember{mutableStateOf(fuel.settings)};var editor by remember{mutableStateOf<FoodEntry?>(null)};var editing by remember{mutableStateOf(false)}
    var replacing by remember{mutableStateOf<String?>(null)};var custom by remember{mutableStateOf(false)}
    val foods=model.content.foods+fuel.customFoods
    val target=if(date==FuelRules.today())FuelRules.target(fuel.settings)else fuel.targets[date]?:0
    val entries=fuel.entries.filter{it.date==date}
    val legacy=s.meals.filter{java.time.Instant.ofEpochMilli(it.at).atZone(java.time.ZoneId.of("Asia/Shanghai")).toLocalDate().toString()==date}
    val kcal=entries.sumOf{it.kcal}+legacy.sumOf{it.kcal}
    val reference=FuelRules.reference(model.content.foods,model.content.mealTemplates.getValue(fuel.scenario),fuel.scenario,fuel.distribution,target,date).map{e->fuel.replacements[FuelRules.replacementKey(date,fuel.scenario,fuel.distribution,target,e.id)]?:e}
    fun edit(e:FoodEntry,record:Boolean,key:String?=null){editor=e;editing=record;replacing=key}
    Page{Eyebrow("DUO FUEL");STitle("今天，吃得有数")
        SourceBadge("参考餐盘 ≠ 实际摄入")
        Disclosure("日期与历史记录：$date"){
            Field("记录日期 YYYY-MM-DD",dateInput,{dateInput=it})
            Action("查看这一天",FuelRules.validDate(dateInput)){date=dateInput}
            Link("回到今天"){date=FuelRules.today();dateInput=date}
        }
        Hero("已记录 ${kcal.roundToInt()} kcal",if(target>0)"参考目标 $target kcal · ${if(kcal<=target)"剩余"else"超出"}参考 ${kotlin.math.abs(target-kcal).roundToInt()} kcal"else"参考目标待确认；已吃记录与参考餐盘分开")
        Copy("蛋白质 ${entries.sumOf{it.protein}.roundToInt()}g · 碳水 ${entries.sumOf{it.carbs}.roundToInt()}g · 脂肪 ${entries.sumOf{it.fat}.roundToInt()}g")
        if(date==FuelRules.today())Action(if(fuel.settings.confirmed)"调整个人资料与目标"else"确认饮食资料与目标"){settingsDraft=fuel.settings;settings=true}
        val profile=s.profile
        val changed=profile!=null&&((profile.age!=null&&profile.age!=fuel.settings.age)||(profile.height!=null&&profile.height!=fuel.settings.height)||(profile.weight!=null&&profile.weight!=fuel.settings.weight)||(profile.sex!=null&&profile.sex!=fuel.settings.sex))
        if(changed)Panel{Copy("个人资料与饮食估算资料不同；历史饮食目标不会被自动改写。");Action("同步档案并重新确认"){settingsDraft=fuel.settings.copy(age=profile!!.age?:fuel.settings.age,height=profile.height?:fuel.settings.height,weight=profile.weight?:fuel.settings.weight,sex=profile.sex?:fuel.settings.sex,manual=0,confirmed=false);settings=true}}
        Link("Duo助手 · 饮食记录说明",ask)
        SportSelect("餐食场景",FuelRules.scenarios,fuel.scenario){model.fuelOptions(it,fuel.distribution)}
        SportSelect("可选营养分配",FuelRules.distributions,fuel.distribution){model.fuelOptions(fuel.scenario,it)}
        val ratios=FuelRules.ratios(fuel.distribution)
        Copy("示例能量分配：蛋白质 ${(ratios[0]*100).roundToInt()}% · 碳水 ${(ratios[1]*100).roundToInt()}% · 脂肪 ${(ratios[2]*100).roundToInt()}%。分配变化不会自动改变全天热量目标。")
        if(!fuel.settings.special){
            Heading("可编辑的一日参考餐盘")
            Copy("餐盘合计 ${reference.sumOf{it.kcal}.roundToInt()} kcal（取整后不一定等于目标）；不会自动记入已吃。")
            FuelRules.meals.forEach{meal->Disclosure("$meal · 参考 ${reference.filter{it.meal==meal}.sumOf{it.kcal}.roundToInt()} kcal"){
                reference.filter{it.meal==meal}.forEach{e->Copy("${e.food.name} · ${e.grams.roundToInt()}g · ${e.kcal.roundToInt()} kcal")
                    Link("换食物或份量：${e.food.name}"){edit(e,false,FuelRules.replacementKey(date,fuel.scenario,fuel.distribution,target,e.id))}
                    Action("吃了，记录 ${e.food.name}"){model.food(e.copy(id=UUID.randomUUID().toString(),date=date))}
                }
            }}
        }else Note("特殊营养需求不自动生成目标或餐盘。可继续记录实际饮食，并与专业人员沟通。")
        Action("手动记录一份食物"){edit(FoodEntry(UUID.randomUUID().toString(),foods.first(),100.0,"午餐",date),false)}
        Heading("$date · 实际饮食记录")
        if(entries.isEmpty()&&legacy.isEmpty())Copy("还没有记录。参考餐盘不算实际摄入，吃了再记录。")
        FuelRules.meals.forEach{meal->val rows=entries.filter{it.meal==meal}
            if(rows.isNotEmpty())Disclosure("$meal · 已记录 ${rows.sumOf{it.kcal}.roundToInt()} kcal",true){
                rows.forEach{e->Copy("${e.food.name} · ${e.grams.roundToInt()}g · ${e.kcal.roundToInt()} kcal");Row{Link("修改 ${e.food.name}"){edit(e,true)};Link("移除"){model.removeFood(e.id)}}}
                Action("收藏本餐搭配"){model.favoriteMeal(date,meal)}
            }
        }
        if(legacy.isNotEmpty())Disclosure("保留的V0.2热量记录",true){Copy("旧记录只有估算热量，未补造克数或三大营养素；热量已计入当天合计。");legacy.forEach{e->Copy("${e.name} · ${e.kcal} kcal");Link("移除此条旧记录"){model.removeMeal(e.id)}}}
        Disclosure("我的常用餐"){
            if(fuel.favorites.isEmpty())Copy("可从已记录的一餐收藏，下次再确认复用。")
            fuel.favorites.forEach{f->Heading(f.name);Copy(f.entries.joinToString(" · "){"${it.food.name} ${it.grams.roundToInt()}g"});Action("我吃了这份，记入 $date"){model.reuseMeal(f.id,date)};Link("移除收藏"){model.removeFavorite(f.id)}}
        }
        Link("按营养标签添加自己的食物"){custom=true}
        Disclosure("热量如何估算？"){Copy("与网页同一食物示例、4/4/9热量算法和参考餐盘逻辑。估算不是测量；高低碳不等于默认减脂处方。");Copy("与网页保持一致：Mifflin–St Jeor静息能量估算乘活动系数；减脂示例在维持量基础上少200kcal，增肌示例多150kcal。仅作为可调整的成人原型起点，不是个体处方。食物按蛋白质×4、碳水×4、脂肪×9估算，额外油脂需单独记录。")}
    }
    if(settings)FuelSettingsDialog(settingsDraft,{if(model.fuelSettings(it))settings=false},{settings=false})
    editor?.let{e->FoodEditor(e,foods,editing,replacing!=null,{entry->
        val success=if(replacing!=null)model.replaceFood(replacing!!,entry)else model.food(entry.copy(date=date))
        if(success){editor=null;replacing=null}
    },{editor=null;replacing=null})}
    if(custom)CustomFoodDialog({if(model.customFood(it))custom=false else model.notice("食物名称重复或营养数值无效，请核对每100g营养标签。")},{custom=false})
}
@Composable private fun FoodEditor(entry:FoodEntry,foods:List<Food>,editing:Boolean,replacing:Boolean,save:(FoodEntry)->Unit,dismiss:()->Unit){
    var name by remember{mutableStateOf(entry.food.name)};var search by remember{mutableStateOf("")};var grams by remember{mutableStateOf(entry.grams.toString())};var meal by remember{mutableStateOf(entry.meal)}
    val food=foods.firstOrNull{it.name==name}?:entry.food;val amount=grams.toDoubleOrNull()
    AlertDialog(onDismissRequest=dismiss,title={Text(if(replacing)"修改参考餐盘（不计入已吃）"else if(editing)"修改实际记录"else"记录实际吃下的")},
        text={Column(Modifier.verticalScroll(rememberScrollState())){SportSelect("餐次",FuelRules.meals,meal){meal=it};Field("搜索食物",search,{search=it})
            SportSelect("食物",foods.filter{it.name.contains(search)}.map{it.name}.ifEmpty{listOf(name)},name){name=it}
            Field("可食份量g（1—2000）",grams,{grams=it},true);Copy("本份约 ${if(amount?.isFinite()==true)(food.kcal*amount/100).roundToInt()else 0} kcal\n未收录食物可按包装标签添加，烹调差异会影响估算。")}},
        confirmButton={TextButton(enabled=amount!=null&&amount.isFinite()&&amount in 1.0..2000.0,onClick={save(entry.copy(food=food,grams=amount!!,meal=meal))}){Text(if(replacing)"应用替换"else"保存记录")}},dismissButton={TextButton(onClick=dismiss){Text("取消")}})
}
@Composable private fun FuelSettingsDialog(old:FuelSettings,save:(FuelSettings)->Unit,dismiss:()->Unit){
    var age by remember{mutableStateOf(old.age.toString())};var height by remember{mutableStateOf(old.height.toString())};var weight by remember{mutableStateOf(old.weight.toString())};var manual by remember{mutableStateOf(old.manual.toString())}
    var sex by remember{mutableStateOf(old.sex)};var activity by remember{mutableStateOf(old.activity)};var goal by remember{mutableStateOf(old.goal)};var special by remember{mutableStateOf(old.special)}
    val s=FuelSettings(age.toIntOrNull()?:0,sex,height.toDoubleOrNull()?:0.0,weight.toDoubleOrNull()?:0.0,activity,goal,manual.toIntOrNull()?:-1,true,special)
    AlertDialog(onDismissRequest=dismiss,title={Text("确认饮食资料与目标")},text={Column(Modifier.verticalScroll(rememberScrollState())){
        Copy("年龄18—80、身高120—230cm、体重35—250kg范围内估算；不能用于所有特殊营养需求。")
        Field("年龄",age,{age=it},true);Field("身高cm",height,{height=it},true);Field("体重kg",weight,{weight=it},true)
        SportSelect("用于公式的性别",listOf("男","女"),if(sex=="male")"男"else"女"){sex=if(it=="男")"male"else"female"}
        val labels=mapOf("久坐为主" to 1.2,"轻度活动" to 1.4,"规律训练 / 活动较多" to 1.6,"体力活动较多" to 1.8)
        SportSelect("日常活动",labels.keys.toList(),labels.entries.first{it.value==activity}.key){activity=labels.getValue(it)}
        SportSelect("饮食目标",listOf("减脂","增肌","维持","日常均衡"),goal){goal=it}
        Field("自定目标kcal（0为估算）",manual,{manual=it},true)
        Tick("存在特殊营养需求，不使用自动目标",special){special=it}
        Copy(if(special)"停止自动估算，保留实际饮食记录。"else if(FuelRules.target(s)>0)"维持量约 ${FuelRules.maintenance(s)} kcal · 目标约 ${FuelRules.target(s)} kcal"else"请核对数值；当前条件不生成参考目标。")
    }},confirmButton={TextButton(enabled=special||FuelRules.target(s)>0,onClick={save(s)}){Text("确认并应用")}},dismissButton={TextButton(onClick=dismiss){Text("取消修改")}})
}
@Composable private fun CustomFoodDialog(save:(Food)->Unit,dismiss:()->Unit){
    var name by remember{mutableStateOf("")};var protein by remember{mutableStateOf("")};var carbs by remember{mutableStateOf("")};var fat by remember{mutableStateOf("")}
    val food=Food(name.trim(),protein.toDoubleOrNull()?:-1.0,carbs.toDoubleOrNull()?:-1.0,fat.toDoubleOrNull()?:-1.0)
    AlertDialog(onDismissRequest=dismiss,title={Text("添加自己的食物")},text={Column(Modifier.verticalScroll(rememberScrollState())){Copy("按每100g可食部分的包装营养标签填写；合计不能超过100g。");Field("食物名称",name,{name=it});Field("蛋白质g",protein,{protein=it},true);Field("碳水g",carbs,{carbs=it},true);Field("脂肪g",fat,{fat=it},true)}},
        confirmButton={TextButton(enabled=food.valid(),onClick={save(food)}){Text("保存食物")}},dismissButton={TextButton(onClick=dismiss){Text("取消")}})
}
